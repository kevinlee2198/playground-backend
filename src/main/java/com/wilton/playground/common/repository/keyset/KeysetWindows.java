package com.wilton.playground.common.repository.keyset;

import com.wilton.playground.common.domain.Scrollable;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

public final class KeysetWindows {

    private static final Logger log = LoggerFactory.getLogger(KeysetWindows.class);

    private KeysetWindows() {}

    /**
     * Executes a keyset-paginated query and builds a Window.
     *
     * <p>This method:
     * <ol>
     *   <li>Extracts keyset values from the ScrollPosition</li>
     *   <li>Builds the WHERE condition for seeking</li>
     *   <li>Fetches limit+1 items to determine hasNext</li>
     *   <li>Builds Window with proper keyset-based positionAt()</li>
     * </ol>
     *
     * <h3>Usage Example</h3>
     * <pre>{@code
     * KeysetConfig<User> config = KeysetConfig.builder(User.class)
     *     .column("createdAt", Instant.class, User::getCreatedAt).descending().done()
     *     .column("id", Long.class, User::getId).descending().done()
     *     .build();
     *
     * Window<User> window = KeysetWindows.execute(
     *     scrollable,
     *     config,
     *     (condition, limit) -> userRepository.findAllWithKeyset(condition, limit)
     * );
     * }</pre>
     *
     * @param <T> the entity type
     * @param scrollable the scroll parameters (position, limit, sort)
     * @param config the keyset configuration defining cursor columns
     * @param queryExecutor function that takes (KeysetCondition, fetchLimit) and returns results.
     *                      The fetchLimit will be requestedLimit + 1 to determine hasNext.
     * @return a Window with proper pagination metadata and keyset positions
     */
    public static <T> Window<T> execute(
            Scrollable scrollable,
            KeysetConfig<T> config,
            BiFunction<KeysetConditionBuilder.KeysetCondition, Integer, List<T>> queryExecutor) {

        log.trace("Executing keyset pagination with scrollable: {}", scrollable);

        KeysetConditionBuilder.KeysetCondition condition = KeysetConditionBuilder.build(scrollable.position(), config);

        log.trace("Built keyset condition: {}", condition);

        int requestedLimit = scrollable.limit().isLimited() ? scrollable.limit().max() : Integer.MAX_VALUE - 1;

        int fetchLimit = requestedLimit + 1;

        log.trace("Fetching {} items (requested: {}, +1 for hasNext)", fetchLimit, requestedLimit);

        List<T> results = queryExecutor.apply(condition, fetchLimit);

        log.trace("Query returned {} results", results.size());

        return buildWindow(results, requestedLimit, config);
    }

    public static <T> Window<T> executeSimple(
            Scrollable scrollable,
            KeysetConfig<T> config,
            BiFunction<Map<String, Object>, Integer, List<T>> queryExecutor) {

        log.trace("Executing simple keyset pagination with scrollable: {}", scrollable);

        Map<String, Object> cursorValues = extractCursorValues(scrollable.position());

        log.trace("Extracted cursor values: {}", cursorValues);

        int requestedLimit = scrollable.limit().isLimited() ? scrollable.limit().max() : Integer.MAX_VALUE - 1;

        int fetchLimit = requestedLimit + 1;

        log.trace("Fetching {} items (requested: {}, +1 for hasNext)", fetchLimit, requestedLimit);

        List<T> results = queryExecutor.apply(cursorValues, fetchLimit);

        log.trace("Query returned {} results", results.size());

        return buildWindow(results, requestedLimit, config);
    }

    public static <T> Window<T> buildWindow(List<T> results, Scrollable scrollable, KeysetConfig<T> config) {

        int requestedLimit = scrollable.limit().isLimited() ? scrollable.limit().max() : results.size();

        return buildWindow(results, requestedLimit, config);
    }

    public static <T> Window<T> empty() {
        log.trace("Creating empty window");
        return Window.from(List.of(), index -> ScrollPosition.keyset(), false);
    }

    private static <T> Window<T> buildWindow(List<T> results, int requestedLimit, KeysetConfig<T> config) {

        boolean hasNext = results.size() > requestedLimit;

        log.trace(
                "Building window: results={}, requestedLimit={}, hasNext={}", results.size(), requestedLimit, hasNext);

        List<T> content = hasNext ? results.subList(0, requestedLimit) : results;

        return Window.from(
                content,
                index -> {
                    T entity = content.get(index);
                    Map<String, Object> cursor = config.extractCursor(entity);
                    log.trace("Extracted cursor for index {}: {}", index, cursor);
                    return ScrollPosition.forward(cursor);
                },
                hasNext);
    }

    private static Map<String, Object> extractCursorValues(ScrollPosition position) {
        if (position.isInitial()) {
            log.trace("Position is initial - returning null cursor values");
            return null;
        }

        if (position instanceof KeysetScrollPosition keysetPosition) {
            Map<String, Object> keys = keysetPosition.getKeys();
            if (keys.isEmpty()) {
                log.trace("Position has empty keys - returning null cursor values");
                return null;
            }
            return keys;
        }

        throw new IllegalArgumentException("KeysetWindows requires keyset-based ScrollPosition. " + "Received: "
                + position.getClass().getSimpleName());
    }
}
