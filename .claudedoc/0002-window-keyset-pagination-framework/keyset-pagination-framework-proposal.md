# Architecture Design Documents

## Native Query Window Builder Framework

**Date**: 2026-01-22
**Status**: Proposed
**Author**: Architecture Review

### Problem Statement

Spring Data JPA's `Window<T>` with `ScrollPosition` works seamlessly with derived queries and JPQL queries, but native queries (needed for PostgreSQL-specific features like `pg_trgm` similarity search) do not support automatic Window generation. The current repository method signature:

```java
@Query(value = "...", nativeQuery = true)
Window<PlaygroundUser> searchUsersBySimilarity(..., ScrollPosition position, Limit limit, Sort sort);
```

Will likely fail at runtime because Spring Data cannot translate `ScrollPosition` and `Sort` into native query pagination.

This pattern will be needed repeatedly for:
- Full-text search with `pg_trgm`
- Geospatial queries with PostGIS
- Complex aggregations
- Recursive CTEs for hierarchical data

### Requirements

1. Support offset-based scrolling (most common for native queries)
2. Work with existing `Scrollable` record: `record Scrollable(ScrollPosition position, Limit limit, Sort sort)`
3. Easy to use from service layer code
4. Handle the "fetch limit+1 to check hasNext" pattern
5. Properly construct `Window` with working `positionAt()` for cursor-based pagination
6. Type-safe and consistent with existing codebase patterns

### Design Options Analysis

#### Option 1: Static Utility Class

```java
public final class NativeQueryWindowBuilder {
    public static <T> Window<T> buildWindow(List<T> results, Scrollable scrollable) { ... }
}
```

**Pros**: Simple, no state, easy to use
**Cons**: Limited flexibility, hard to extend

#### Option 2: Builder Pattern

```java
Window<T> window = NativeQueryWindowBuilder.<T>builder()
    .results(results)
    .scrollable(scrollable)
    .build();
```

**Pros**: Readable, extensible
**Cons**: Verbose for simple cases, more boilerplate

#### Option 3: Functional Interface Approach

```java
public interface NativeQueryExecutor<T> {
    List<T> execute(long offset, int limit);
}

Window<T> window = NativeQueryWindows.execute(executor, scrollable);
```

**Pros**: Encapsulates the fetch logic, handles limit+1 internally
**Cons**: Requires lambda/method reference, slightly more complex

### Recommended Approach: Hybrid Utility + Functional

Combine a utility class with a functional interface for maximum flexibility:

1. **Simple case**: When you already have results, use static method
2. **Complex case**: When you need the limit+1 pattern handled, use functional approach

### Proposed Implementation

#### Core Classes

**Location**: `src/main/java/com/wilton/playground/common/repository/NativeQueryWindows.java`

```java
package com.wilton.playground.common.repository;

import com.wilton.playground.common.domain.Scrollable;
import java.util.List;
import java.util.function.BiFunction;
import org.springframework.data.domain.OffsetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

/**
 * Utility for building Spring Data {@link Window} results from native/custom queries
 * that don't support automatic Window generation.
 *
 * <p>Spring Data JPA only supports {@code Window<T>} with {@code ScrollPosition} for
 * derived queries and JPQL queries. Native queries require manual Window construction.
 *
 * <h2>Usage Patterns</h2>
 *
 * <h3>Pattern 1: Execute with limit+1 handling</h3>
 * <pre>{@code
 * Window<User> window = NativeQueryWindows.execute(
 *     scrollable,
 *     (offset, fetchLimit) -> repository.searchNative(query, offset, fetchLimit)
 * );
 * }</pre>
 *
 * <h3>Pattern 2: Build from pre-fetched results</h3>
 * <pre>{@code
 * List<User> results = repository.searchNative(query, offset, limit + 1);
 * Window<User> window = NativeQueryWindows.buildWindow(results, scrollable);
 * }</pre>
 */
public final class NativeQueryWindows {

    private NativeQueryWindows() {
        // Utility class
    }

    /**
     * Executes a native query with proper limit+1 handling and builds a Window.
     *
     * <p>This method:
     * <ol>
     *   <li>Extracts offset from ScrollPosition (must be offset-based)</li>
     *   <li>Fetches limit+1 items to determine hasNext</li>
     *   <li>Builds Window with proper positionAt() support</li>
     * </ol>
     *
     * @param scrollable the scroll parameters (position, limit, sort)
     * @param queryExecutor function that takes (offset, fetchLimit) and returns results
     * @param <T> the entity type
     * @return a Window with proper pagination metadata
     * @throws IllegalArgumentException if ScrollPosition is not offset-based
     */
    public static <T> Window<T> execute(
            Scrollable scrollable,
            BiFunction<Long, Integer, List<T>> queryExecutor) {

        long offset = extractOffset(scrollable.position());
        int requestedLimit = scrollable.limit().isLimited()
                ? scrollable.limit().max()
                : Integer.MAX_VALUE - 1; // Prevent overflow when adding 1

        // Fetch one extra to determine hasNext
        int fetchLimit = requestedLimit + 1;
        List<T> results = queryExecutor.apply(offset, fetchLimit);

        return buildWindowInternal(results, offset, requestedLimit);
    }

    /**
     * Builds a Window from pre-fetched results that were fetched with limit+1.
     *
     * <p>Use this when you've already fetched results with the limit+1 pattern
     * and just need to construct the Window.
     *
     * @param results the fetched results (should be fetched with limit+1)
     * @param scrollable the original scroll parameters
     * @param <T> the entity type
     * @return a Window with proper pagination metadata
     * @throws IllegalArgumentException if ScrollPosition is not offset-based
     */
    public static <T> Window<T> buildWindow(List<T> results, Scrollable scrollable) {
        long offset = extractOffset(scrollable.position());
        int requestedLimit = scrollable.limit().isLimited()
                ? scrollable.limit().max()
                : results.size();

        return buildWindowInternal(results, offset, requestedLimit);
    }

    /**
     * Builds a Window from results without the limit+1 pattern.
     *
     * <p>Use this when you know the exact hasNext status from another source
     * (e.g., a count query or when fetching all results).
     *
     * @param results the fetched results (exact, not limit+1)
     * @param scrollable the original scroll parameters
     * @param hasNext whether more results exist beyond this page
     * @param <T> the entity type
     * @return a Window with proper pagination metadata
     */
    public static <T> Window<T> buildWindowExact(
            List<T> results,
            Scrollable scrollable,
            boolean hasNext) {

        long offset = extractOffset(scrollable.position());
        return createWindow(results, offset, hasNext);
    }

    /**
     * Creates an empty Window at the given scroll position.
     *
     * @param scrollable the scroll parameters
     * @param <T> the entity type
     * @return an empty Window with hasNext=false
     */
    public static <T> Window<T> empty(Scrollable scrollable) {
        long offset = extractOffset(scrollable.position());
        return createWindow(List.of(), offset, false);
    }

    /**
     * Creates an empty Window at the initial position.
     *
     * @param <T> the entity type
     * @return an empty Window at offset 0 with hasNext=false
     */
    public static <T> Window<T> empty() {
        return createWindow(List.of(), 0L, false);
    }

    // ========== Internal Methods ==========

    private static <T> Window<T> buildWindowInternal(List<T> results, long offset, int requestedLimit) {
        boolean hasNext = results.size() > requestedLimit;

        // Trim to requested limit if we fetched extra
        List<T> content = hasNext
                ? results.subList(0, requestedLimit)
                : results;

        return createWindow(content, offset, hasNext);
    }

    private static <T> Window<T> createWindow(List<T> content, long baseOffset, boolean hasNext) {
        return Window.from(
                content,
                index -> ScrollPosition.offset(baseOffset + index + 1),
                hasNext
        );
    }

    private static long extractOffset(ScrollPosition position) {
        if (position instanceof OffsetScrollPosition offsetPosition) {
            return offsetPosition.getOffset();
        }
        if (position.isInitial()) {
            return 0L;
        }
        throw new IllegalArgumentException(
                "NativeQueryWindows only supports offset-based ScrollPosition. " +
                "Received: " + position.getClass().getSimpleName() + ". " +
                "For keyset pagination with native queries, use a different approach."
        );
    }
}
```

#### Functional Interface (Optional Enhancement)

**Location**: `src/main/java/com/wilton/playground/common/repository/NativeQueryFetcher.java`

```java
package com.wilton.playground.common.repository;

import java.util.List;

/**
 * Functional interface for native query execution with offset pagination.
 *
 * @param <T> the entity type
 */
@FunctionalInterface
public interface NativeQueryFetcher<T> {

    /**
     * Executes the native query with the given pagination parameters.
     *
     * @param offset the starting offset (0-based)
     * @param limit the maximum number of results to fetch
     * @return the list of results
     */
    List<T> fetch(long offset, int limit);
}
```

### Usage Examples

#### Example 1: Simple Native Query Service

```java
@Service
public class UserSearchServiceImpl implements UserSearchService {

    private final EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> searchUsers(String query, Scrollable scrollable, String excludedUserId) {

        return NativeQueryWindows.execute(
                scrollable,
                (offset, fetchLimit) -> executeSearchQuery(query, excludedUserId, offset, fetchLimit)
        );
    }

    private List<PlaygroundUser> executeSearchQuery(String query, String excludedUserId, long offset, int limit) {
        String sql = """
            SELECT u.*,
                   GREATEST(
                       similarity(:query, COALESCE(u.first_name, '')),
                       similarity(:query, COALESCE(u.last_name, '')),
                       similarity(:query, COALESCE(u.display_name, '')),
                       similarity(:query, COALESCE(u.email, ''))
                   ) as max_similarity
            FROM playground_user u
            WHERE u.id != :excludedUserId
              AND (
                  u.first_name % :query
                  OR u.last_name % :query
                  OR u.display_name % :query
                  OR u.email % :query
              )
            ORDER BY max_similarity DESC
            LIMIT :limit OFFSET :offset
            """;

        return entityManager.createNativeQuery(sql, PlaygroundUser.class)
                .setParameter("query", query)
                .setParameter("excludedUserId", excludedUserId)
                .setParameter("limit", limit)
                .setParameter("offset", offset)
                .getResultList();
    }
}
```

#### Example 2: Repository with Spring Data Native Query

When using Spring Data's `@Query(nativeQuery = true)`, change the repository to return `List` instead of `Window`:

```java
public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, String> {

    // Changed from Window<PlaygroundUser> to List<PlaygroundUser>
    @Query(value = """
        SELECT u.*,
               GREATEST(
                   similarity(:query, COALESCE(u.first_name, '')),
                   similarity(:query, COALESCE(u.last_name, '')),
                   similarity(:query, COALESCE(u.display_name, '')),
                   similarity(:query, COALESCE(u.email, ''))
               ) as max_similarity
        FROM playground_user u
        WHERE u.id != :excludedUserId
          AND (u.first_name % :query OR u.last_name % :query OR u.display_name % :query OR u.email % :query)
        ORDER BY max_similarity DESC
        LIMIT :limit OFFSET :offset
        """, nativeQuery = true)
    List<PlaygroundUser> searchUsersBySimilarity(
            @Param("query") String query,
            @Param("excludedUserId") String excludedUserId,
            @Param("offset") long offset,
            @Param("limit") int limit);
}
```

Service layer:

```java
@Service
public class PlaygroundUserServiceImpl implements PlaygroundUserService {

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> searchUsers(String query, Scrollable scrollable, PlaygroundPrincipal principal) {
        String excludedUserId = principal != null ? principal.id() : "";

        return NativeQueryWindows.execute(
                scrollable,
                (offset, fetchLimit) -> playgroundUserRepository.searchUsersBySimilarity(
                        query, excludedUserId, offset, fetchLimit.intValue())
        );
    }
}
```

#### Example 3: With Empty Result Handling

```java
@Override
public Window<Game> searchNearbyGames(double lat, double lng, double radiusKm, Scrollable scrollable) {
    if (radiusKm <= 0) {
        return NativeQueryWindows.empty();
    }

    return NativeQueryWindows.execute(
            scrollable,
            (offset, fetchLimit) -> gameRepository.findWithinRadius(lat, lng, radiusKm, offset, fetchLimit)
    );
}
```

#### Example 4: Integration with AbstractConnectionService

For use with the existing permission-checking pattern:

```java
public class GameSearchConnectionService extends AbstractConnectionService<Game, GameSearchQuery> {

    @Override
    protected Window<Game> fetchFromDb(GameSearchQuery query) {
        return NativeQueryWindows.execute(
                query.toScrollable(),
                (offset, fetchLimit) -> gameRepository.searchNative(
                        query.getSearchTerm(),
                        query.getSportTypes(),
                        offset,
                        fetchLimit
                )
        );
    }
}
```

### Testing Considerations

```java
@Test
void shouldBuildWindowWithHasNextTrue() {
    // Given: 21 results for limit of 20 (fetched with limit+1)
    List<String> results = IntStream.range(0, 21)
            .mapToObj(i -> "item" + i)
            .toList();
    Scrollable scrollable = new Scrollable(
            ScrollPosition.offset(),
            Limit.of(20),
            Sort.unsorted()
    );

    // When
    Window<String> window = NativeQueryWindows.buildWindow(results, scrollable);

    // Then
    assertThat(window.hasNext()).isTrue();
    assertThat(window.getContent()).hasSize(20);
    assertThat(window.positionAt(0)).isEqualTo(ScrollPosition.offset(1));
    assertThat(window.positionAt(19)).isEqualTo(ScrollPosition.offset(20));
}

@Test
void shouldBuildWindowWithHasNextFalse() {
    // Given: 15 results for limit of 20
    List<String> results = IntStream.range(0, 15)
            .mapToObj(i -> "item" + i)
            .toList();
    Scrollable scrollable = new Scrollable(
            ScrollPosition.offset(),
            Limit.of(20),
            Sort.unsorted()
    );

    // When
    Window<String> window = NativeQueryWindows.buildWindow(results, scrollable);

    // Then
    assertThat(window.hasNext()).isFalse();
    assertThat(window.getContent()).hasSize(15);
}

@Test
void shouldHandleOffsetContinuation() {
    // Given: continuing from offset 20
    List<String> results = List.of("item20", "item21", "item22");
    Scrollable scrollable = new Scrollable(
            ScrollPosition.offset(20),
            Limit.of(10),
            Sort.unsorted()
    );

    // When
    Window<String> window = NativeQueryWindows.buildWindow(results, scrollable);

    // Then
    assertThat(window.positionAt(0)).isEqualTo(ScrollPosition.offset(21));
    assertThat(window.positionAt(2)).isEqualTo(ScrollPosition.offset(23));
}

@Test
void shouldRejectKeysetPosition() {
    Scrollable scrollable = new Scrollable(
            ScrollPosition.keyset(),
            Limit.of(20),
            Sort.unsorted()
    );

    assertThatThrownBy(() -> NativeQueryWindows.empty(scrollable))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("offset-based");
}
```

### Migration Path

1. **Create** `NativeQueryWindows` utility class
2. **Update** `PlaygroundUserRepository.searchUsersBySimilarity()` to return `List` with explicit LIMIT/OFFSET
3. **Update** `PlaygroundUserServiceImpl.searchUsers()` to use `NativeQueryWindows.execute()`
4. **Add** unit tests for the utility
5. **Document** the pattern for future native query implementations

### Alternatives Considered

#### Keyset Pagination for Native Queries

For true cursor-based pagination with native queries, a different approach would be needed:

```java
public static <T, K> Window<T> executeKeyset(
        ScrollPosition position,
        Limit limit,
        Function<K, List<T>> queryWithCursor,
        Function<T, K> cursorExtractor) { ... }
```

This is more complex and not included in the initial implementation. Can be added if needed.

#### Spring Data's `Slice` Instead of `Window`

`Slice<T>` could be used as an alternative, but `Window<T>` is preferred because:
- It supports `positionAt()` for cursor generation
- It's the pattern already established in the codebase
- It integrates with GraphQL connection types

### Decision

Implement the **Hybrid Utility + Functional** approach as described above. This provides:
- Simple API for common cases
- Flexibility for complex scenarios
- Consistency with existing codebase patterns
- Clear separation of concerns (query execution vs. window construction)
- Easy testability

### File Locations

| File | Path |
|------|------|
| Main utility | `src/main/java/com/wilton/playground/common/repository/NativeQueryWindows.java` |
| Tests | `src/test/java/com/wilton/playground/common/repository/NativeQueryWindowsTest.java` |

---

## Keyset Pagination Framework for Native Queries

**Date**: 2026-01-22
**Status**: Proposed
**Author**: Architecture Review

### Problem Statement

The existing `NativeQueryWindows` utility supports offset-based pagination, but offset pagination has fundamental performance problems:

- `OFFSET 10000 LIMIT 20` still scans 10,000 rows before returning 20
- O(n) performance that degrades as users page deeper
- Not suitable for infinite scroll UIs or real-time data

**Keyset pagination** (also called cursor-based or seek pagination) solves these issues:

- `WHERE (score, id) < (:last_score, :last_id) ORDER BY score DESC, id DESC LIMIT 20`
- O(1) with proper indexing - jumps directly to the right position
- Stable cursor even when data changes

### Requirements

1. Support keyset pagination for native queries
2. Allow specifying which columns form the cursor (e.g., `["similarity_score", "id"]`)
3. Extract cursor values from result rows automatically
4. Build proper `WHERE` clause conditions for the keyset
5. Handle the first page (no keyset yet) vs subsequent pages
6. Work with the existing `Scrollable` record and Spring's `KeysetScrollPosition`
7. Handle composite cursors with multiple columns
8. Handle different sort directions (ASC vs DESC)
9. Handle NULL values in sort columns

### Design Overview

#### Core Components

```
+------------------+     +--------------------+     +------------------+
| KeysetConfig<T>  | --> | KeysetCondition    | --> | SQL WHERE clause |
| - columns        |     | Builder            |     |                  |
| - extractors     |     +--------------------+     +------------------+
+------------------+              |
        |                        |
        v                        v
+------------------+     +--------------------+
| KeysetWindows    |     | Window<T> with     |
| - execute()      | --> | keyset positions   |
+------------------+     +--------------------+
```

### Detailed Design

#### 1. KeysetColumn - Defines a Single Cursor Column

**Location**: `src/main/java/com/wilton/playground/common/repository/keyset/KeysetColumn.java`

```java
package com.wilton.playground.common.repository.keyset;

import java.util.function.Function;
import org.springframework.data.domain.Sort;

/**
 * Defines a column that participates in keyset pagination.
 *
 * <p>A keyset cursor typically consists of multiple columns to ensure uniqueness.
 * For example: (similarity_score DESC, id DESC) where similarity_score provides
 * ordering and id ensures uniqueness when scores are equal.
 *
 * @param <T> the entity type
 * @param <V> the column value type (must be Comparable)
 */
public record KeysetColumn<T, V extends Comparable<? super V>>(
        String columnName,
        String sqlColumnName,
        Function<T, V> valueExtractor,
        Sort.Direction direction,
        Class<V> valueType,
        NullHandling nullHandling
) {
    /**
     * How to handle NULL values in this column.
     */
    public enum NullHandling {
        /** NULLs sort first (PostgreSQL default for DESC) */
        NULLS_FIRST,
        /** NULLs sort last (PostgreSQL default for ASC) */
        NULLS_LAST
    }

    /**
     * Creates a builder for a keyset column.
     */
    public static <T, V extends Comparable<? super V>> Builder<T, V> builder(
            String columnName,
            Class<V> valueType) {
        return new Builder<>(columnName, valueType);
    }

    public static class Builder<T, V extends Comparable<? super V>> {
        private final String columnName;
        private final Class<V> valueType;
        private String sqlColumnName;
        private Function<T, V> valueExtractor;
        private Sort.Direction direction = Sort.Direction.DESC;
        private NullHandling nullHandling;

        private Builder(String columnName, Class<V> valueType) {
            this.columnName = columnName;
            this.valueType = valueType;
            this.sqlColumnName = columnName; // Default: same as logical name
        }

        public Builder<T, V> sqlColumn(String sqlColumnName) {
            this.sqlColumnName = sqlColumnName;
            return this;
        }

        public Builder<T, V> extractor(Function<T, V> extractor) {
            this.valueExtractor = extractor;
            return this;
        }

        public Builder<T, V> direction(Sort.Direction direction) {
            this.direction = direction;
            return this;
        }

        public Builder<T, V> ascending() {
            this.direction = Sort.Direction.ASC;
            return this;
        }

        public Builder<T, V> descending() {
            this.direction = Sort.Direction.DESC;
            return this;
        }

        public Builder<T, V> nullsFirst() {
            this.nullHandling = NullHandling.NULLS_FIRST;
            return this;
        }

        public Builder<T, V> nullsLast() {
            this.nullHandling = NullHandling.NULLS_LAST;
            return this;
        }

        public KeysetColumn<T, V> build() {
            if (valueExtractor == null) {
                throw new IllegalStateException("Value extractor is required");
            }
            // Default null handling based on direction (PostgreSQL behavior)
            if (nullHandling == null) {
                nullHandling = direction == Sort.Direction.DESC
                        ? NullHandling.NULLS_FIRST
                        : NullHandling.NULLS_LAST;
            }
            return new KeysetColumn<>(
                    columnName, sqlColumnName, valueExtractor,
                    direction, valueType, nullHandling
            );
        }
    }

    /**
     * Extracts the value from an entity and returns it as Object for the cursor map.
     */
    public Object extractValue(T entity) {
        return valueExtractor.apply(entity);
    }

    /**
     * Returns the comparison operator based on sort direction.
     * For "seek after" semantics (forward pagination):
     * - DESC: we want values LESS than the cursor (older/smaller)
     * - ASC: we want values GREATER than the cursor (newer/larger)
     */
    public String getComparisonOperator() {
        return direction == Sort.Direction.DESC ? "<" : ">";
    }

    /**
     * Returns the SQL ORDER BY clause fragment for this column.
     */
    public String getOrderByClause() {
        String nullsClause = switch (nullHandling) {
            case NULLS_FIRST -> " NULLS FIRST";
            case NULLS_LAST -> " NULLS LAST";
        };
        return sqlColumnName + " " + direction.name() + nullsClause;
    }
}
```

#### 2. KeysetConfig - Configuration for a Keyset Cursor

**Location**: `src/main/java/com/wilton/playground/common/repository/keyset/KeysetConfig.java`

```java
package com.wilton.playground.common.repository.keyset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.data.domain.Sort;

/**
 * Configuration for keyset-based pagination on a specific entity type.
 *
 * <p>Defines the columns that form the cursor and how to extract values from entities.
 * The columns are ordered - the first column is the primary sort key, subsequent
 * columns are tiebreakers. The last column should typically be a unique identifier.
 *
 * <h2>Example Usage</h2>
 * <pre>{@code
 * KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
 *     .column("similarity_score", Double.class, UserSearchResult::getSimilarityScore)
 *         .descending()
 *         .done()
 *     .column("id", String.class, UserSearchResult::getId)
 *         .descending()
 *         .done()
 *     .build();
 * }</pre>
 *
 * @param <T> the entity type
 */
public record KeysetConfig<T>(
        Class<T> entityClass,
        List<KeysetColumn<T, ?>> columns
) {
    public KeysetConfig {
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("At least one keyset column is required");
        }
        columns = List.copyOf(columns); // Immutable copy
    }

    /**
     * Creates a builder for keyset configuration.
     */
    public static <T> Builder<T> builder(Class<T> entityClass) {
        return new Builder<>(entityClass);
    }

    /**
     * Extracts cursor values from an entity as a Map.
     * The map keys are the column names, values are the extracted values.
     *
     * @param entity the entity to extract cursor from
     * @return map of column names to values, suitable for KeysetScrollPosition
     */
    public Map<String, Object> extractCursor(T entity) {
        Map<String, Object> cursor = new LinkedHashMap<>();
        for (KeysetColumn<T, ?> column : columns) {
            cursor.put(column.columnName(), column.extractValue(entity));
        }
        return cursor;
    }

    /**
     * Generates the ORDER BY clause for this keyset configuration.
     *
     * @return SQL ORDER BY clause (without the "ORDER BY" keywords)
     */
    public String generateOrderByClause() {
        return columns.stream()
                .map(KeysetColumn::getOrderByClause)
                .reduce((a, b) -> a + ", " + b)
                .orElseThrow();
    }

    /**
     * Generates a Spring Data Sort object for this keyset configuration.
     */
    public Sort toSort() {
        List<Sort.Order> orders = new ArrayList<>();
        for (KeysetColumn<T, ?> column : columns) {
            Sort.Order order = new Sort.Order(column.direction(), column.columnName());
            // Handle null handling
            order = switch (column.nullHandling()) {
                case NULLS_FIRST -> order.nullsFirst();
                case NULLS_LAST -> order.nullsLast();
            };
            orders.add(order);
        }
        return Sort.by(orders);
    }

    public static class Builder<T> {
        private final Class<T> entityClass;
        private final List<KeysetColumn<T, ?>> columns = new ArrayList<>();

        private Builder(Class<T> entityClass) {
            this.entityClass = entityClass;
        }

        /**
         * Adds a column to the keyset with a simple configuration.
         */
        public <V extends Comparable<? super V>> Builder<T> column(
                String name,
                Class<V> type,
                Function<T, V> extractor) {
            columns.add(KeysetColumn.<T, V>builder(name, type)
                    .extractor(extractor)
                    .build());
            return this;
        }

        /**
         * Adds a column with full configuration via nested builder.
         */
        public <V extends Comparable<? super V>> ColumnBuilder<T, V> column(
                String name,
                Class<V> type) {
            return new ColumnBuilder<>(this, name, type);
        }

        public KeysetConfig<T> build() {
            return new KeysetConfig<>(entityClass, columns);
        }

        // Package-private for ColumnBuilder
        void addColumn(KeysetColumn<T, ?> column) {
            columns.add(column);
        }
    }

    public static class ColumnBuilder<T, V extends Comparable<? super V>> {
        private final Builder<T> parent;
        private final KeysetColumn.Builder<T, V> columnBuilder;

        private ColumnBuilder(Builder<T> parent, String name, Class<V> type) {
            this.parent = parent;
            this.columnBuilder = KeysetColumn.builder(name, type);
        }

        public ColumnBuilder<T, V> sqlColumn(String sqlColumnName) {
            columnBuilder.sqlColumn(sqlColumnName);
            return this;
        }

        public ColumnBuilder<T, V> extractor(Function<T, V> extractor) {
            columnBuilder.extractor(extractor);
            return this;
        }

        public ColumnBuilder<T, V> ascending() {
            columnBuilder.ascending();
            return this;
        }

        public ColumnBuilder<T, V> descending() {
            columnBuilder.descending();
            return this;
        }

        public ColumnBuilder<T, V> nullsFirst() {
            columnBuilder.nullsFirst();
            return this;
        }

        public ColumnBuilder<T, V> nullsLast() {
            columnBuilder.nullsLast();
            return this;
        }

        /**
         * Finishes this column and returns to the parent builder.
         */
        public Builder<T> done() {
            parent.addColumn(columnBuilder.build());
            return parent;
        }
    }
}
```

#### 3. KeysetConditionBuilder - Generates SQL WHERE Clauses

**Location**: `src/main/java/com/wilton/playground/common/repository/keyset/KeysetConditionBuilder.java`

```java
package com.wilton.playground.common.repository.keyset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;

/**
 * Builds SQL WHERE clause conditions for keyset pagination.
 *
 * <h2>The Row Value Comparison Pattern</h2>
 *
 * <p>For a keyset with columns (score DESC, id DESC), the condition to get the next page
 * after cursor (0.85, "user-123") is:
 *
 * <pre>{@code
 * WHERE (score, id) < (0.85, 'user-123')
 * -- which expands to:
 * WHERE score < 0.85
 *    OR (score = 0.85 AND id < 'user-123')
 * }</pre>
 *
 * <p>This ensures we get all rows that come after the cursor row in the sort order.
 *
 * <h2>NULL Handling</h2>
 *
 * <p>NULL values require special handling because NULL comparisons in SQL don't work
 * like regular comparisons:
 * <ul>
 *   <li>For NULLS FIRST with DESC: NULLs come first, so we skip NULLs when seeking after a non-NULL</li>
 *   <li>For NULLS LAST with ASC: NULLs come last, so we include NULLs when seeking after any value</li>
 * </ul>
 */
public final class KeysetConditionBuilder {

    private KeysetConditionBuilder() {}

    /**
     * Result of building a keyset condition, containing the SQL fragment and parameter values.
     */
    public record KeysetCondition(
            String sql,
            Map<String, Object> parameters
    ) {
        /**
         * Returns an empty condition (no WHERE clause needed for first page).
         */
        public static KeysetCondition empty() {
            return new KeysetCondition("", Map.of());
        }

        public boolean isEmpty() {
            return sql == null || sql.isBlank();
        }
    }

    /**
     * Builds the keyset WHERE condition from a ScrollPosition.
     *
     * @param position the scroll position (must be keyset-based or initial)
     * @param config the keyset configuration
     * @param <T> the entity type
     * @return the condition with SQL and parameters
     */
    public static <T> KeysetCondition build(
            ScrollPosition position,
            KeysetConfig<T> config) {

        if (position.isInitial()) {
            return KeysetCondition.empty();
        }

        if (!(position instanceof KeysetScrollPosition keysetPosition)) {
            throw new IllegalArgumentException(
                    "Expected KeysetScrollPosition but got: " + position.getClass().getSimpleName());
        }

        Map<String, Object> keys = keysetPosition.getKeys();
        if (keys.isEmpty()) {
            return KeysetCondition.empty();
        }

        return buildCondition(keys, config);
    }

    /**
     * Builds the keyset WHERE condition from explicit cursor values.
     *
     * @param cursorValues map of column names to their cursor values
     * @param config the keyset configuration
     * @param <T> the entity type
     * @return the condition with SQL and parameters
     */
    public static <T> KeysetCondition build(
            Map<String, Object> cursorValues,
            KeysetConfig<T> config) {

        if (cursorValues == null || cursorValues.isEmpty()) {
            return KeysetCondition.empty();
        }

        return buildCondition(cursorValues, config);
    }

    private static <T> KeysetCondition buildCondition(
            Map<String, Object> cursorValues,
            KeysetConfig<T> config) {

        List<KeysetColumn<T, ?>> columns = config.columns();
        List<String> orConditions = new ArrayList<>();
        Map<String, Object> parameters = new java.util.LinkedHashMap<>();

        // Build the expanded row value comparison
        // For (a DESC, b DESC, c DESC) after cursor (va, vb, vc):
        // WHERE a < va
        //    OR (a = va AND b < vb)
        //    OR (a = va AND b = vb AND c < vc)

        for (int i = 0; i < columns.size(); i++) {
            List<String> andConditions = new ArrayList<>();

            // All preceding columns must be equal
            for (int j = 0; j < i; j++) {
                KeysetColumn<T, ?> col = columns.get(j);
                Object value = cursorValues.get(col.columnName());
                String paramName = "keyset_" + col.columnName();

                if (value == null) {
                    andConditions.add(col.sqlColumnName() + " IS NULL");
                } else {
                    andConditions.add(col.sqlColumnName() + " = :" + paramName);
                    parameters.put(paramName, value);
                }
            }

            // The i-th column uses the comparison operator
            KeysetColumn<T, ?> targetCol = columns.get(i);
            Object targetValue = cursorValues.get(targetCol.columnName());
            String targetParam = "keyset_" + targetCol.columnName();

            String comparison = buildColumnComparison(targetCol, targetValue, targetParam);
            if (comparison != null) {
                andConditions.add(comparison);
                if (targetValue != null) {
                    parameters.put(targetParam, targetValue);
                }
            }

            if (!andConditions.isEmpty()) {
                String andClause = andConditions.size() == 1
                        ? andConditions.get(0)
                        : "(" + String.join(" AND ", andConditions) + ")";
                orConditions.add(andClause);
            }
        }

        if (orConditions.isEmpty()) {
            return KeysetCondition.empty();
        }

        String sql = orConditions.size() == 1
                ? orConditions.get(0)
                : "(" + String.join(" OR ", orConditions) + ")";

        return new KeysetCondition(sql, parameters);
    }

    /**
     * Builds the comparison condition for a single column.
     * Handles NULL values based on the column's null handling configuration.
     */
    private static <T> String buildColumnComparison(
            KeysetColumn<T, ?> column,
            Object value,
            String paramName) {

        String sqlCol = column.sqlColumnName();
        String op = column.getComparisonOperator();
        boolean isDesc = column.direction() == Sort.Direction.DESC;
        boolean nullsFirst = column.nullHandling() == KeysetColumn.NullHandling.NULLS_FIRST;

        if (value == null) {
            // Cursor value is NULL
            // If NULLS FIRST: rows after NULL are non-NULL rows (for DESC: smaller values)
            // If NULLS LAST: no rows come after NULL (it's last)
            if (nullsFirst) {
                // After NULL comes non-NULL values
                return sqlCol + " IS NOT NULL";
            } else {
                // NULL is last, nothing comes after it
                return null; // No condition - this branch yields no results
            }
        } else {
            // Cursor value is non-NULL
            // Basic comparison, but we may need to include NULLs depending on null handling
            String basicCondition = sqlCol + " " + op + " :" + paramName;

            // For DESC with NULLS FIRST: NULLs come before non-NULL, so after non-NULL we don't include NULLs
            // For DESC with NULLS LAST: NULLs come after non-NULL, so after non-NULL we DO include NULLs
            // For ASC with NULLS FIRST: NULLs come before non-NULL, so after non-NULL we don't include NULLs
            // For ASC with NULLS LAST: NULLs come after non-NULL, so after non-NULL we DO include NULLs

            boolean includeNulls = (isDesc && !nullsFirst) || (!isDesc && !nullsFirst);

            if (includeNulls) {
                return "(" + basicCondition + " OR " + sqlCol + " IS NULL)";
            } else {
                return basicCondition;
            }
        }
    }
}
```

#### 4. KeysetWindows - Main API for Keyset Pagination

**Location**: `src/main/java/com/wilton/playground/common/repository/keyset/KeysetWindows.java`

```java
package com.wilton.playground.common.repository.keyset;

import com.wilton.playground.common.domain.Scrollable;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.springframework.data.domain.KeysetScrollPosition;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

/**
 * Utility for building Spring Data {@link Window} results from native queries
 * using keyset (cursor-based) pagination.
 *
 * <h2>Why Keyset Pagination?</h2>
 *
 * <p>Offset pagination (`OFFSET 10000 LIMIT 20`) has O(n) performance because the database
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
 * <h2>Repository Method Pattern</h2>
 *
 * <p>The repository method should accept the keyset condition as a parameter:
 *
 * <pre>{@code
 * @Query(value = """
 *     SELECT u.*, similarity(:query, u.name) as max_similarity
 *     FROM users u
 *     WHERE u.active = true
 *       AND (:keysetCondition = '' OR :keysetCondition)
 *     ORDER BY max_similarity DESC, u.id DESC
 *     LIMIT :limit
 *     """, nativeQuery = true)
 * List<User> searchUsers(
 *     @Param("query") String query,
 *     @Param("keysetCondition") String keysetCondition,
 *     @Param("limit") int limit,
 *     // Individual keyset parameters...
 *     @Param("keyset_similarity_score") Double lastScore,
 *     @Param("keyset_id") String lastId
 * );
 * }</pre>
 *
 * <p>Or use EntityManager for more dynamic queries.
 */
public final class KeysetWindows {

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
     * @param scrollable the scroll parameters (position, limit, sort)
     * @param config the keyset configuration defining cursor columns
     * @param queryExecutor function that takes (KeysetCondition, fetchLimit) and returns results
     * @param <T> the entity type
     * @return a Window with proper pagination metadata and keyset positions
     */
    public static <T> Window<T> execute(
            Scrollable scrollable,
            KeysetConfig<T> config,
            BiFunction<KeysetConditionBuilder.KeysetCondition, Integer, List<T>> queryExecutor) {

        // Build keyset condition from scroll position
        KeysetConditionBuilder.KeysetCondition condition =
                KeysetConditionBuilder.build(scrollable.position(), config);

        int requestedLimit = scrollable.limit().isLimited()
                ? scrollable.limit().max()
                : Integer.MAX_VALUE - 1;

        // Fetch one extra to determine hasNext
        int fetchLimit = requestedLimit + 1;
        List<T> results = queryExecutor.apply(condition, fetchLimit);

        return buildWindow(results, requestedLimit, config);
    }

    /**
     * Simplified execution when the query executor only needs cursor values.
     *
     * @param scrollable the scroll parameters
     * @param config the keyset configuration
     * @param queryExecutor function that takes (cursorMap or null, fetchLimit) and returns results
     * @param <T> the entity type
     * @return a Window with proper pagination metadata
     */
    public static <T> Window<T> executeSimple(
            Scrollable scrollable,
            KeysetConfig<T> config,
            BiFunction<Map<String, Object>, Integer, List<T>> queryExecutor) {

        Map<String, Object> cursorValues = extractCursorValues(scrollable.position());

        int requestedLimit = scrollable.limit().isLimited()
                ? scrollable.limit().max()
                : Integer.MAX_VALUE - 1;

        int fetchLimit = requestedLimit + 1;
        List<T> results = queryExecutor.apply(cursorValues, fetchLimit);

        return buildWindow(results, requestedLimit, config);
    }

    /**
     * Builds a Window from pre-fetched results using keyset positions.
     *
     * @param results the fetched results (should be fetched with limit+1)
     * @param scrollable the original scroll parameters
     * @param config the keyset configuration for cursor extraction
     * @param <T> the entity type
     * @return a Window with keyset-based positions
     */
    public static <T> Window<T> buildWindow(
            List<T> results,
            Scrollable scrollable,
            KeysetConfig<T> config) {

        int requestedLimit = scrollable.limit().isLimited()
                ? scrollable.limit().max()
                : results.size();

        return buildWindow(results, requestedLimit, config);
    }

    /**
     * Creates an empty Window with keyset positions.
     *
     * @param <T> the entity type
     * @return an empty Window with hasNext=false
     */
    public static <T> Window<T> empty() {
        return Window.from(
                List.of(),
                index -> ScrollPosition.keyset(),
                false
        );
    }

    // ========== Internal Methods ==========

    private static <T> Window<T> buildWindow(
            List<T> results,
            int requestedLimit,
            KeysetConfig<T> config) {

        boolean hasNext = results.size() > requestedLimit;

        // Trim to requested limit if we fetched extra
        List<T> content = hasNext
                ? results.subList(0, requestedLimit)
                : results;

        // Build Window with keyset position function
        return Window.from(
                content,
                index -> {
                    T entity = content.get(index);
                    Map<String, Object> cursor = config.extractCursor(entity);
                    return ScrollPosition.forward(cursor);
                },
                hasNext
        );
    }

    private static Map<String, Object> extractCursorValues(ScrollPosition position) {
        if (position.isInitial()) {
            return null;
        }
        if (position instanceof KeysetScrollPosition keysetPosition) {
            Map<String, Object> keys = keysetPosition.getKeys();
            return keys.isEmpty() ? null : keys;
        }
        throw new IllegalArgumentException(
                "KeysetWindows requires keyset-based ScrollPosition. " +
                "Received: " + position.getClass().getSimpleName());
    }
}
```

#### 5. KeysetQueryBuilder - Helper for Building Complete Queries

**Location**: `src/main/java/com/wilton/playground/common/repository/keyset/KeysetQueryBuilder.java`

```java
package com.wilton.playground.common.repository.keyset;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.util.Map;

/**
 * Helper for building and executing keyset-paginated native queries.
 *
 * <p>This builder helps construct the complete SQL query with proper WHERE clause
 * injection for keyset conditions.
 *
 * <h2>Usage</h2>
 *
 * <pre>{@code
 * List<User> results = KeysetQueryBuilder.create(entityManager)
 *     .sql("""
 *         SELECT u.*, similarity(:query, u.name) as max_similarity
 *         FROM users u
 *         WHERE u.active = true
 *         """)
 *     .keysetConfig(config)
 *     .keysetCondition(condition)
 *     .orderBy("max_similarity DESC, u.id DESC")
 *     .limit(fetchLimit)
 *     .parameter("query", searchQuery)
 *     .resultClass(User.class)
 *     .execute();
 * }</pre>
 */
public final class KeysetQueryBuilder {

    private final EntityManager entityManager;
    private String baseSql;
    private KeysetConditionBuilder.KeysetCondition keysetCondition;
    private String orderByClause;
    private int limit;
    private final Map<String, Object> parameters = new java.util.LinkedHashMap<>();
    private Class<?> resultClass;

    private KeysetQueryBuilder(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public static KeysetQueryBuilder create(EntityManager entityManager) {
        return new KeysetQueryBuilder(entityManager);
    }

    /**
     * Sets the base SQL query (without keyset WHERE clause, ORDER BY, or LIMIT).
     * The query should include any non-keyset WHERE conditions.
     */
    public KeysetQueryBuilder sql(String sql) {
        this.baseSql = sql.trim();
        return this;
    }

    /**
     * Sets the keyset condition to inject into the query.
     */
    public KeysetQueryBuilder keysetCondition(KeysetConditionBuilder.KeysetCondition condition) {
        this.keysetCondition = condition;
        return this;
    }

    /**
     * Sets the ORDER BY clause (without "ORDER BY" keyword).
     * This should match the keyset configuration's column order.
     */
    public KeysetQueryBuilder orderBy(String orderBy) {
        this.orderByClause = orderBy;
        return this;
    }

    /**
     * Uses the keyset configuration to generate the ORDER BY clause.
     */
    public <T> KeysetQueryBuilder orderBy(KeysetConfig<T> config) {
        this.orderByClause = config.generateOrderByClause();
        return this;
    }

    public KeysetQueryBuilder limit(int limit) {
        this.limit = limit;
        return this;
    }

    public KeysetQueryBuilder parameter(String name, Object value) {
        this.parameters.put(name, value);
        return this;
    }

    public KeysetQueryBuilder parameters(Map<String, Object> params) {
        this.parameters.putAll(params);
        return this;
    }

    public KeysetQueryBuilder resultClass(Class<?> resultClass) {
        this.resultClass = resultClass;
        return this;
    }

    /**
     * Builds and executes the query, returning results.
     */
    @SuppressWarnings("unchecked")
    public <T> java.util.List<T> execute() {
        String sql = buildSql();
        Query query = resultClass != null
                ? entityManager.createNativeQuery(sql, resultClass)
                : entityManager.createNativeQuery(sql);

        // Set user parameters
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            query.setParameter(entry.getKey(), entry.getValue());
        }

        // Set keyset parameters
        if (keysetCondition != null && !keysetCondition.isEmpty()) {
            for (Map.Entry<String, Object> entry : keysetCondition.parameters().entrySet()) {
                query.setParameter(entry.getKey(), entry.getValue());
            }
        }

        return query.getResultList();
    }

    private String buildSql() {
        StringBuilder sql = new StringBuilder(baseSql);

        // Inject keyset condition
        if (keysetCondition != null && !keysetCondition.isEmpty()) {
            // Check if base SQL already has WHERE
            String upperSql = baseSql.toUpperCase();
            if (upperSql.contains("WHERE")) {
                sql.append(" AND ").append(keysetCondition.sql());
            } else {
                sql.append(" WHERE ").append(keysetCondition.sql());
            }
        }

        // Add ORDER BY
        if (orderByClause != null && !orderByClause.isBlank()) {
            sql.append(" ORDER BY ").append(orderByClause);
        }

        // Add LIMIT
        if (limit > 0) {
            sql.append(" LIMIT ").append(limit);
        }

        return sql.toString();
    }

    /**
     * Returns the built SQL for debugging/logging purposes.
     */
    public String toSql() {
        return buildSql();
    }
}
```

### Usage Examples

#### Example 1: User Search with Similarity Score

```java
@Service
public class PlaygroundUserServiceImpl implements PlaygroundUserService {

    private static final KeysetConfig<UserSearchResult> USER_SEARCH_KEYSET =
            KeysetConfig.builder(UserSearchResult.class)
                    .column("similarity_score", Double.class)
                        .sqlColumn("max_similarity")
                        .extractor(UserSearchResult::getSimilarityScore)
                        .descending()
                        .nullsLast()  // Users with no matching score last
                        .done()
                    .column("id", String.class)
                        .extractor(UserSearchResult::getId)
                        .descending()
                        .done()
                    .build();

    private final EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    public Window<UserSearchResult> searchUsers(
            String query,
            Scrollable scrollable,
            PlaygroundPrincipal principal) {

        String excludedUserId = principal != null ? principal.id() : "";

        return KeysetWindows.execute(
                scrollable,
                USER_SEARCH_KEYSET,
                (condition, fetchLimit) -> executeSearchQuery(
                        query, excludedUserId, condition, fetchLimit)
        );
    }

    private List<UserSearchResult> executeSearchQuery(
            String query,
            String excludedUserId,
            KeysetConditionBuilder.KeysetCondition condition,
            int limit) {

        return KeysetQueryBuilder.create(entityManager)
                .sql("""
                    SELECT u.id, u.email, u.first_name, u.last_name, u.display_name,
                           GREATEST(
                               similarity(:query, COALESCE(u.first_name, '')),
                               similarity(:query, COALESCE(u.last_name, '')),
                               similarity(:query, COALESCE(u.display_name, '')),
                               similarity(:query, COALESCE(u.email, ''))
                           ) as max_similarity
                    FROM playground_user u
                    WHERE u.id != :excludedUserId
                      AND (
                          u.first_name % :query
                          OR u.last_name % :query
                          OR u.display_name % :query
                          OR u.email % :query
                      )
                    """)
                .keysetCondition(condition)
                .orderBy(USER_SEARCH_KEYSET)
                .limit(limit)
                .parameter("query", query)
                .parameter("excludedUserId", excludedUserId)
                .resultClass(UserSearchResult.class)
                .execute();
    }
}

// Result class to hold the computed similarity score
public record UserSearchResult(
        String id,
        String email,
        String firstName,
        String lastName,
        String displayName,
        Double similarityScore  // Maps to max_similarity column
) {
    public Double getSimilarityScore() {
        return similarityScore;
    }

    public String getId() {
        return id;
    }
}
```

#### Example 2: Using with Spring Data Repository (Simpler Approach)

For cases where you want to keep using `@Query` annotations, you can pass cursor values directly:

```java
public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, String> {

    /**
     * Search users with keyset pagination.
     * The keyset condition is built by the caller and parameters are passed individually.
     */
    @Query(value = """
        SELECT u.*, max_sim.score as similarity_score
        FROM playground_user u
        CROSS JOIN LATERAL (
            SELECT GREATEST(
                similarity(:query, COALESCE(u.first_name, '')),
                similarity(:query, COALESCE(u.last_name, '')),
                similarity(:query, COALESCE(u.display_name, '')),
                similarity(:query, COALESCE(u.email, ''))
            ) as score
        ) max_sim
        WHERE u.id != :excludedUserId
          AND (u.first_name % :query OR u.last_name % :query
               OR u.display_name % :query OR u.email % :query)
          AND (
              :lastScore IS NULL
              OR max_sim.score < :lastScore
              OR (max_sim.score = :lastScore AND u.id < :lastId)
          )
        ORDER BY max_sim.score DESC, u.id DESC
        LIMIT :limit
        """, nativeQuery = true)
    List<PlaygroundUser> searchUsersWithKeyset(
            @Param("query") String query,
            @Param("excludedUserId") String excludedUserId,
            @Param("lastScore") Double lastScore,
            @Param("lastId") String lastId,
            @Param("limit") int limit);
}
```

Service layer:

```java
@Service
public class PlaygroundUserServiceImpl implements PlaygroundUserService {

    private static final KeysetConfig<PlaygroundUser> USER_KEYSET =
            KeysetConfig.builder(PlaygroundUser.class)
                    .column("similarity_score", Double.class, u -> null)  // Extracted separately
                    .column("id", String.class, PlaygroundUser::getId)
                    .build();

    @Override
    @Transactional(readOnly = true)
    public Window<PlaygroundUser> searchUsers(
            String query,
            Scrollable scrollable,
            PlaygroundPrincipal principal) {

        String excludedUserId = principal != null ? principal.id() : "";

        return KeysetWindows.executeSimple(
                scrollable,
                USER_KEYSET,
                (cursorValues, fetchLimit) -> {
                    Double lastScore = cursorValues != null
                            ? (Double) cursorValues.get("similarity_score")
                            : null;
                    String lastId = cursorValues != null
                            ? (String) cursorValues.get("id")
                            : null;

                    return playgroundUserRepository.searchUsersWithKeyset(
                            query, excludedUserId, lastScore, lastId, fetchLimit);
                }
        );
    }
}
```

#### Example 3: Game Search with Multiple Sort Options

```java
@Service
public class GameSearchServiceImpl implements GameSearchService {

    // Keyset for games sorted by start time (most recent first)
    private static final KeysetConfig<Game> GAME_BY_TIME_KEYSET =
            KeysetConfig.builder(Game.class)
                    .column("startTime", java.time.Instant.class)
                        .sqlColumn("start_time")
                        .extractor(Game::getStartTime)
                        .descending()
                        .nullsLast()
                        .done()
                    .column("id", Long.class)
                        .extractor(Game::getId)
                        .descending()
                        .done()
                    .build();

    // Keyset for games sorted by distance (nearest first)
    private static final KeysetConfig<GameWithDistance> GAME_BY_DISTANCE_KEYSET =
            KeysetConfig.builder(GameWithDistance.class)
                    .column("distance", Double.class)
                        .sqlColumn("distance_meters")
                        .extractor(GameWithDistance::getDistance)
                        .ascending()  // Nearest first
                        .nullsLast()  // Games without location last
                        .done()
                    .column("id", Long.class)
                        .extractor(GameWithDistance::getId)
                        .ascending()
                        .done()
                    .build();

    @Override
    public Window<GameWithDistance> searchNearbyGames(
            double lat, double lng, double radiusKm,
            Scrollable scrollable) {

        return KeysetWindows.execute(
                scrollable,
                GAME_BY_DISTANCE_KEYSET,
                (condition, fetchLimit) -> KeysetQueryBuilder.create(entityManager)
                        .sql("""
                            SELECT g.*,
                                   ST_Distance(
                                       g.location::geography,
                                       ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography
                                   ) as distance_meters
                            FROM game g
                            WHERE ST_DWithin(
                                g.location::geography,
                                ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography,
                                :radiusMeters
                            )
                            """)
                        .keysetCondition(condition)
                        .orderBy(GAME_BY_DISTANCE_KEYSET)
                        .limit(fetchLimit)
                        .parameter("lat", lat)
                        .parameter("lng", lng)
                        .parameter("radiusMeters", radiusKm * 1000)
                        .resultClass(GameWithDistance.class)
                        .execute()
        );
    }
}
```

### GraphQL Integration

The keyset pagination integrates seamlessly with Spring GraphQL's connection types:

```java
@QueryMapping
public Window<PlaygroundUserGraphQLDto> searchUsers(
        @Argument String query,
        ScrollSubrange subrange,
        @AuthenticationPrincipal PlaygroundPrincipal principal) {

    // ScrollSubrange automatically handles keyset cursors from GraphQL
    ScrollPosition position = subrange.position().orElse(ScrollPosition.keyset());
    Limit limit = Limit.of(subrange.count().orElse(20));
    Sort sort = USER_SEARCH_KEYSET.toSort();

    Scrollable scrollable = new Scrollable(position, limit, sort);

    return playgroundUserService
            .searchUsers(query, scrollable, principal)
            .map(user -> conversionService.convert(user, PlaygroundUserGraphQLDto.class));
}
```

### Testing

```java
@Test
void shouldBuildKeysetConditionForFirstPage() {
    KeysetConfig<User> config = KeysetConfig.builder(User.class)
            .column("score", Double.class, User::getScore)
            .column("id", String.class, User::getId)
            .build();

    KeysetConditionBuilder.KeysetCondition condition =
            KeysetConditionBuilder.build(ScrollPosition.keyset(), config);

    assertThat(condition.isEmpty()).isTrue();
}

@Test
void shouldBuildKeysetConditionForSubsequentPage() {
    KeysetConfig<User> config = KeysetConfig.builder(User.class)
            .column("score", Double.class)
                .extractor(User::getScore)
                .descending()
                .done()
            .column("id", String.class)
                .extractor(User::getId)
                .descending()
                .done()
            .build();

    Map<String, Object> cursor = Map.of("score", 0.85, "id", "user-123");
    ScrollPosition position = ScrollPosition.forward(cursor);

    KeysetConditionBuilder.KeysetCondition condition =
            KeysetConditionBuilder.build(position, config);

    assertThat(condition.isEmpty()).isFalse();
    assertThat(condition.sql()).contains("score < :keyset_score");
    assertThat(condition.sql()).contains("score = :keyset_score AND id < :keyset_id");
    assertThat(condition.parameters()).containsEntry("keyset_score", 0.85);
    assertThat(condition.parameters()).containsEntry("keyset_id", "user-123");
}

@Test
void shouldExtractCursorFromEntity() {
    KeysetConfig<User> config = KeysetConfig.builder(User.class)
            .column("score", Double.class, User::getScore)
            .column("id", String.class, User::getId)
            .build();

    User user = new User("user-456", 0.92);

    Map<String, Object> cursor = config.extractCursor(user);

    assertThat(cursor)
            .containsEntry("score", 0.92)
            .containsEntry("id", "user-456");
}

@Test
void shouldBuildWindowWithKeysetPositions() {
    KeysetConfig<User> config = KeysetConfig.builder(User.class)
            .column("score", Double.class, User::getScore)
            .column("id", String.class, User::getId)
            .build();

    List<User> results = List.of(
            new User("user-1", 0.95),
            new User("user-2", 0.90),
            new User("user-3", 0.85)
    );
    Scrollable scrollable = new Scrollable(
            ScrollPosition.keyset(),
            Limit.of(2),
            config.toSort()
    );

    Window<User> window = KeysetWindows.buildWindow(results, scrollable, config);

    assertThat(window.hasNext()).isTrue();
    assertThat(window.getContent()).hasSize(2);

    // Verify keyset positions
    ScrollPosition pos0 = window.positionAt(0);
    assertThat(pos0).isInstanceOf(KeysetScrollPosition.class);
    KeysetScrollPosition keyset0 = (KeysetScrollPosition) pos0;
    assertThat(keyset0.getKeys()).containsEntry("score", 0.95).containsEntry("id", "user-1");
}

@Test
void shouldHandleNullValuesInCursor() {
    KeysetConfig<User> config = KeysetConfig.builder(User.class)
            .column("score", Double.class)
                .extractor(User::getScore)
                .descending()
                .nullsLast()
                .done()
            .column("id", String.class)
                .extractor(User::getId)
                .descending()
                .done()
            .build();

    // Cursor with NULL score
    Map<String, Object> cursor = new LinkedHashMap<>();
    cursor.put("score", null);
    cursor.put("id", "user-123");
    ScrollPosition position = ScrollPosition.forward(cursor);

    KeysetConditionBuilder.KeysetCondition condition =
            KeysetConditionBuilder.build(position, config);

    // For NULLS LAST, nothing comes after NULL
    // The condition should handle this edge case
    assertThat(condition.sql()).contains("IS NULL");
}
```

### Index Recommendations

For optimal keyset pagination performance, create composite indexes matching the sort order:

```sql
-- For user search by similarity
CREATE INDEX idx_user_search_keyset
ON playground_user (id DESC);

-- For computed columns, consider a materialized view or expression index
-- (pg_trgm similarity cannot be directly indexed)

-- For game search by time
CREATE INDEX idx_game_time_keyset
ON game (start_time DESC NULLS LAST, id DESC);

-- For game search by location (PostGIS)
CREATE INDEX idx_game_location
ON game USING GIST (location);
```

### File Locations

| File | Path |
|------|------|
| KeysetColumn | `src/main/java/com/wilton/playground/common/repository/keyset/KeysetColumn.java` |
| KeysetConfig | `src/main/java/com/wilton/playground/common/repository/keyset/KeysetConfig.java` |
| KeysetConditionBuilder | `src/main/java/com/wilton/playground/common/repository/keyset/KeysetConditionBuilder.java` |
| KeysetWindows | `src/main/java/com/wilton/playground/common/repository/keyset/KeysetWindows.java` |
| KeysetQueryBuilder | `src/main/java/com/wilton/playground/common/repository/keyset/KeysetQueryBuilder.java` |
| Tests | `src/test/java/com/wilton/playground/common/repository/keyset/KeysetWindowsTest.java` |

### Migration Path

1. **Phase 1**: Create the keyset pagination framework classes
2. **Phase 2**: Add `UserSearchResult` DTO for user search
3. **Phase 3**: Update `PlaygroundUserServiceImpl.searchUsers()` to use keyset pagination
4. **Phase 4**: Update GraphQL controller to use keyset positions
5. **Phase 5**: Add composite indexes for performance
6. **Phase 6**: Migrate other native queries (geospatial, etc.)

### Comparison: Offset vs Keyset

| Aspect | Offset | Keyset |
|--------|--------|--------|
| Performance | O(n) - degrades with depth | O(1) - constant time |
| Stability | Unstable (page shift on insert/delete) | Stable (cursor points to exact position) |
| Random access | Supported (jump to page 50) | Not supported (must traverse from start) |
| Implementation | Simple | More complex |
| Index usage | Can use index for ORDER BY | Requires composite index matching sort |
| Use case | Admin UIs, small datasets | Infinite scroll, large datasets, real-time |

### Decision

Implement the keyset pagination framework as described. Use it for:
- User search with similarity scores (high-volume, infinite scroll)
- Game search with distance (location-based, potentially large results)
- Any native query with computed columns requiring efficient deep pagination

Keep offset pagination (`NativeQueryWindows`) for:
- Simple admin queries with small result sets
- Cases where random page access is required
