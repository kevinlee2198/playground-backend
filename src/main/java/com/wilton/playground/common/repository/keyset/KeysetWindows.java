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

/**
 * Utility for building Spring Data {@link Window} results from native queries
 * using keyset (cursor-based) pagination.
 *
 * <h2>Why Keyset Pagination?</h2>
 *
 * <p>Offset pagination ({@code OFFSET 10000 LIMIT 20}) has O(n) performance because the database
 * must scan and skip 10,000 rows before returning 20. Keyset pagination uses a WHERE clause
 * to jump directly to the right position, achieving O(1) performance with proper indexing.
 *
 * <h2>Usage Pattern</h2>
 *
 * <pre>{@code
 * // 1. Define the keyset configuration once (could be a constant)
 * KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
 *     .column("similarity_score", Double.class)
 *         .sqlColumn("max_similarity")
 *         .extractor(UserSearchResult::getSimilarityScore)
 *         .descending()
 *         .done()
 *     .column("id", String.class)
 *         .extractor(UserSearchResult::getId)
 *         .descending()
 *         .done()
 *     .build();
 *
 * // 2. In service method, use KeysetWindows.execute()
 * Window<UserSearchResult> window = KeysetWindows.execute(
 *     scrollable,
 *     config,
 *     (condition, limit) -> repository.searchUsers(query, condition, limit)
 * );
 * }</pre>
 *
 * <h2>Repository Method Patterns</h2>
 *
 * <h3>Pattern 1: Using KeysetCondition (Recommended for Native Queries)</h3>
 *
 * <p>The repository method accepts the keyset condition as a parameter:
 *
 * <pre>{@code
 * @Query(value = """
 *     SELECT u.*, similarity(:query, u.name) as max_similarity
 *     FROM users u
 *     WHERE u.active = true
 *       AND (:#{#condition.sql()} = '' OR (:#{#condition.sql()}))
 *     ORDER BY max_similarity DESC, u.id DESC
 *     LIMIT :limit
 *     """, nativeQuery = true)
 * List<User> searchUsers(
 *     @Param("query") String query,
 *     @Param("condition") KeysetConditionBuilder.KeysetCondition condition,
 *     @Param("limit") int limit
 * );
 * }</pre>
 *
 * <h3>Pattern 2: Using EntityManager (Most Flexible)</h3>
 *
 * <pre>{@code
 * public List<User> searchUsers(String query, KeysetConditionBuilder.KeysetCondition condition, int limit) {
 *     String sql = """
 *         SELECT u.*, similarity(:query, u.name) as max_similarity
 *         FROM users u
 *         WHERE u.active = true
 *         """ + (condition.isEmpty() ? "" : " AND (" + condition.sql() + ")") + """
 *         ORDER BY max_similarity DESC, u.id DESC
 *         LIMIT :limit
 *         """;
 *
 *     Query nativeQuery = entityManager.createNativeQuery(sql, User.class)
 *         .setParameter("query", query)
 *         .setParameter("limit", limit);
 *
 *     condition.parameters().forEach(nativeQuery::setParameter);
 *     return nativeQuery.getResultList();
 * }
 * }</pre>
 *
 * <h3>Pattern 3: Using Simple Cursor Values (For @Query Methods)</h3>
 *
 * <pre>{@code
 * // Use executeSimple() instead of execute()
 * Window<UserSearchResult> window = KeysetWindows.executeSimple(
 *     scrollable,
 *     config,
 *     (cursorMap, limit) -> {
 *         Double lastScore = cursorMap != null ? (Double) cursorMap.get("similarity_score") : null;
 *         String lastId = cursorMap != null ? (String) cursorMap.get("id") : null;
 *         return repository.searchUsers(query, lastScore, lastId, limit);
 *     }
 * );
 *
 * // Repository method
 * @Query(value = """
 *     SELECT u.*, similarity(:query, u.name) as max_similarity
 *     FROM users u
 *     WHERE u.active = true
 *       AND (:lastScore IS NULL
 *            OR max_similarity < :lastScore
 *            OR (max_similarity = :lastScore AND u.id < :lastId))
 *     ORDER BY max_similarity DESC, u.id DESC
 *     LIMIT :limit
 *     """, nativeQuery = true)
 * List<User> searchUsers(
 *     @Param("query") String query,
 *     @Param("lastScore") Double lastScore,
 *     @Param("lastId") String lastId,
 *     @Param("limit") int limit
 * );
 * }</pre>
 *
 * <h2>Spring GraphQL Integration</h2>
 *
 * <p>The {@link Window} returned by this class creates {@link KeysetScrollPosition} cursors
 * that are compatible with Spring GraphQL's cursor-based pagination. Each cursor is a
 * base64-encoded JSON map of keyset column values.
 *
 * <p>Example cursor: {@code {"similarity_score": 0.85, "id": "user-123"}}
 *
 * @see KeysetConfig
 * @see KeysetConditionBuilder
 * @see Window
 */
public final class KeysetWindows {

    private static final Logger log = LoggerFactory.getLogger(KeysetWindows.class);

    private KeysetWindows() {
        // Utility class - prevent instantiation
    }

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

        // Build keyset condition from scroll position
        KeysetConditionBuilder.KeysetCondition condition = KeysetConditionBuilder.build(scrollable.position(), config);

        log.trace("Built keyset condition: {}", condition);

        int requestedLimit = scrollable.limit().isLimited() ? scrollable.limit().max() : Integer.MAX_VALUE - 1;

        // Fetch one extra to determine hasNext
        int fetchLimit = requestedLimit + 1;

        log.trace("Fetching {} items (requested: {}, +1 for hasNext)", fetchLimit, requestedLimit);

        List<T> results = queryExecutor.apply(condition, fetchLimit);

        log.trace("Query returned {} results", results.size());

        return buildWindow(results, requestedLimit, config);
    }

    /**
     * Simplified execution when the query executor only needs cursor values.
     *
     * <p>This is useful when using Spring Data {@code @Query} methods that accept
     * individual keyset parameters rather than a condition object.
     *
     * <h3>Usage Example</h3>
     * <pre>{@code
     * Window<User> window = KeysetWindows.executeSimple(
     *     scrollable,
     *     config,
     *     (cursorMap, limit) -> {
     *         Long lastId = cursorMap != null ? (Long) cursorMap.get("id") : null;
     *         Instant lastCreatedAt = cursorMap != null ? (Instant) cursorMap.get("createdAt") : null;
     *         return repository.findUsers(lastCreatedAt, lastId, limit);
     *     }
     * );
     * }</pre>
     *
     * @param <T> the entity type
     * @param scrollable the scroll parameters
     * @param config the keyset configuration
     * @param queryExecutor function that takes (cursorMap or null, fetchLimit) and returns results.
     *                      The cursorMap will be null for the first page.
     *                      The fetchLimit will be requestedLimit + 1 to determine hasNext.
     * @return a Window with proper pagination metadata
     */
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

    /**
     * Builds a Window from pre-fetched results using keyset positions.
     *
     * <p>Use this method when you've already fetched results with limit+1 and want to
     * construct the Window manually.
     *
     * <h3>Usage Example</h3>
     * <pre>{@code
     * int requestedLimit = 20;
     * List<User> results = repository.findUsers(requestedLimit + 1);
     * Window<User> window = KeysetWindows.buildWindow(results, scrollable, config);
     * }</pre>
     *
     * @param <T> the entity type
     * @param results the fetched results (should be fetched with limit+1)
     * @param scrollable the original scroll parameters
     * @param config the keyset configuration for cursor extraction
     * @return a Window with keyset-based positions
     */
    public static <T> Window<T> buildWindow(List<T> results, Scrollable scrollable, KeysetConfig<T> config) {

        int requestedLimit = scrollable.limit().isLimited() ? scrollable.limit().max() : results.size();

        return buildWindow(results, requestedLimit, config);
    }

    /**
     * Creates an empty Window with keyset positions.
     *
     * <p>Use this when you know there are no results (e.g., early exit conditions).
     *
     * @param <T> the entity type
     * @return an empty Window with hasNext=false
     */
    public static <T> Window<T> empty() {
        log.trace("Creating empty window");
        return Window.from(List.of(), index -> ScrollPosition.keyset(), false);
    }

    // ========== Internal Methods ==========

    /**
     * Builds a Window from results and requested limit.
     *
     * <p>This is the core method that implements the limit+1 pattern:
     * <ul>
     *   <li>If results.size() &gt; requestedLimit, hasNext = true and we trim to requestedLimit</li>
     *   <li>Otherwise, hasNext = false and we return all results</li>
     * </ul>
     *
     * <p>For each result, we extract the cursor values and create a {@link KeysetScrollPosition}
     * via {@link ScrollPosition#forward(Map)}. This ensures compatibility with Spring GraphQL's
     * cursor encoding.
     *
     * @param <T> the entity type
     * @param results the fetched results (with limit+1)
     * @param requestedLimit the original requested limit
     * @param config the keyset configuration for cursor extraction
     * @return a Window with proper pagination metadata
     */
    private static <T> Window<T> buildWindow(List<T> results, int requestedLimit, KeysetConfig<T> config) {

        boolean hasNext = results.size() > requestedLimit;

        log.trace(
                "Building window: results={}, requestedLimit={}, hasNext={}", results.size(), requestedLimit, hasNext);

        // Trim to requested limit if we fetched extra
        List<T> content = hasNext ? results.subList(0, requestedLimit) : results;

        // Build Window with keyset position function
        // CRITICAL: Use ScrollPosition.forward(cursor) to create KeysetScrollPosition
        // for Spring GraphQL compatibility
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

    /**
     * Extracts cursor values from a ScrollPosition.
     *
     * <p>Returns null for initial positions or empty keyset positions.
     * Throws IllegalArgumentException if the position is not keyset-based.
     *
     * @param position the scroll position
     * @return map of cursor values, or null if initial/empty
     * @throws IllegalArgumentException if position is not KeysetScrollPosition or initial
     */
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
