package com.wilton.playground.common.repository.keyset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.springframework.data.domain.KeysetScrollPosition;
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
 * // Example 1: User search results ordered by similarity score, then by ID
 * KeysetConfig<UserSearchResult> config = KeysetConfig.builder(UserSearchResult.class)
 *     .column("similarity_score", Double.class, UserSearchResult::getSimilarityScore)
 *         .descending()
 *         .done()
 *     .column("id", String.class, UserSearchResult::getId)
 *         .descending()
 *         .done()
 *     .build();
 *
 * // Example 2: Simple column addition without custom configuration
 * KeysetConfig<User> simpleConfig = KeysetConfig.builder(User.class)
 *     .column("createdAt", Instant.class, User::getCreatedAt) // Uses defaults
 *     .column("id", Long.class, User::getId)
 *     .build();
 *
 * // Example 3: Using sqlColumn for database column name mapping
 * KeysetConfig<UserSearchResult> mappedConfig = KeysetConfig.builder(UserSearchResult.class)
 *     .column("score", Double.class)
 *         .sqlColumn("similarity_score")  // Different DB column name
 *         .extractor(UserSearchResult::getSimilarityScore)
 *         .descending()
 *         .nullsLast()
 *         .done()
 *     .column("id", String.class)
 *         .extractor(UserSearchResult::getId)
 *         .descending()
 *         .done()
 *     .build();
 *
 * // Usage: Extract cursor from entity
 * UserSearchResult result = ...;
 * Map<String, Object> cursor = config.extractCursor(result);
 * // cursor = {"similarity_score": 0.95, "id": "user123"}
 *
 * // Usage: Generate ORDER BY clause for SQL
 * String orderBy = config.generateOrderByClause();
 * // orderBy = "similarity_score DESC NULLS FIRST, id DESC NULLS FIRST"
 *
 * // Usage: Convert to Spring Data Sort
 * Sort sort = config.toSort();
 * }</pre>
 *
 * <h2>Design Notes</h2>
 * <ul>
 *   <li>Columns are preserved in insertion order (important for cursor semantics)</li>
 *   <li>At least one column is required</li>
 *   <li>The columns list is made immutable via {@link List#copyOf(java.util.Collection)}</li>
 *   <li>Two builder patterns are supported:
 *     <ul>
 *       <li>Simple: {@code .column(name, type, extractor)} for quick setup with defaults</li>
 *       <li>Nested: {@code .column(name, type).extractor(...).descending().done()} for full control</li>
 *     </ul>
 *   </li>
 * </ul>
 *
 * @param <T> the entity type
 * @param entityClass the class of the entity type
 * @param columns the ordered list of columns that form the keyset cursor
 */
public record KeysetConfig<T>(Class<T> entityClass, List<KeysetColumn<T, ?>> columns) {
    /**
     * Compact constructor that validates inputs and makes the columns list immutable.
     *
     * @throws IllegalArgumentException if columns is null or empty
     */
    public KeysetConfig {
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("At least one keyset column is required");
        }
        columns = List.copyOf(columns); // Immutable copy
    }

    /**
     * Creates a builder for keyset configuration.
     *
     * @param <T> the entity type
     * @param entityClass the class of the entity type
     * @return a new builder instance
     */
    public static <T> Builder<T> builder(Class<T> entityClass) {
        return new Builder<>(entityClass);
    }

    /**
     * Extracts cursor values from an entity as a Map.
     *
     * <p>The map preserves column order (LinkedHashMap) and uses column names as keys.
     * This map can be passed to {@link KeysetScrollPosition} for cursor-based pagination.
     *
     * <p>Example:
     * <pre>{@code
     * UserSearchResult result = new UserSearchResult("user123", 0.95, ...);
     * Map<String, Object> cursor = config.extractCursor(result);
     * // cursor = {"similarity_score": 0.95, "id": "user123"}
     * }</pre>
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
     * <p>This produces the SQL fragment (without "ORDER BY" keywords) that can be used
     * in native queries or JPQL queries.
     *
     * <p>Example output:
     * <pre>
     * similarity_score DESC NULLS FIRST, id DESC NULLS FIRST
     * </pre>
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
     *
     * <p>This can be used with Spring Data repositories that accept Sort parameters,
     * or combined with Pageable for traditional offset-based pagination.
     *
     * <p>Note: The Sort uses the logical column names (not SQL column names).
     * This is appropriate for JPA repositories where column names map to entity fields.
     *
     * @return a Sort object with proper direction and null handling
     */
    public Sort toSort() {
        List<Sort.Order> orders = new ArrayList<>();
        for (KeysetColumn<T, ?> column : columns) {
            Sort.Order order = new Sort.Order(column.direction(), column.columnName());
            // Apply null handling
            order = switch (column.nullHandling()) {
                case NULLS_FIRST -> order.nullsFirst();
                case NULLS_LAST -> order.nullsLast();
            };
            orders.add(order);
        }
        return Sort.by(orders);
    }

    /**
     * Fluent builder for constructing KeysetConfig instances.
     *
     * <p>Supports two patterns for adding columns:
     * <ol>
     *   <li>Simple: {@code .column(name, type, extractor)} - uses default configuration</li>
     *   <li>Nested: {@code .column(name, type).extractor(...).descending().done()} - full control</li>
     * </ol>
     *
     * @param <T> the entity type
     */
    public static class Builder<T> {
        private final Class<T> entityClass;
        private final List<KeysetColumn<T, ?>> columns = new ArrayList<>();

        private Builder(Class<T> entityClass) {
            this.entityClass = entityClass;
        }

        /**
         * Adds a column to the keyset with simple configuration (uses defaults).
         *
         * <p>This is a convenience method for adding columns quickly. The column will use:
         * <ul>
         *   <li>Default sort direction: DESC</li>
         *   <li>Default null handling: NULLS_FIRST for DESC, NULLS_LAST for ASC</li>
         *   <li>SQL column name same as logical name</li>
         * </ul>
         *
         * @param <V> the column value type (must be Comparable)
         * @param name the column name (used for both logical and SQL names)
         * @param type the class of the value type
         * @param extractor function to extract the value from an entity
         * @return this builder
         */
        public <V extends Comparable<? super V>> Builder<T> column(
                String name, Class<V> type, Function<T, V> extractor) {
            columns.add(
                    KeysetColumn.<T, V>builder(name, type).extractor(extractor).build());
            return this;
        }

        /**
         * Starts building a column with full configuration via nested builder.
         *
         * <p>Use this method when you need to customize:
         * <ul>
         *   <li>SQL column name different from logical name</li>
         *   <li>Sort direction (ascending/descending)</li>
         *   <li>Null handling (nulls first/last)</li>
         * </ul>
         *
         * <p>Remember to call {@code .done()} to finish the column and return to the parent builder.
         *
         * @param <V> the column value type (must be Comparable)
         * @param name the logical column name
         * @param type the class of the value type
         * @return a ColumnBuilder for chaining configuration
         */
        public <V extends Comparable<? super V>> ColumnBuilder<T, V> column(String name, Class<V> type) {
            return new ColumnBuilder<>(this, name, type);
        }

        /**
         * Builds the KeysetConfig instance.
         *
         * @return a new KeysetConfig
         * @throws IllegalArgumentException if no columns have been added
         */
        public KeysetConfig<T> build() {
            return new KeysetConfig<>(entityClass, columns);
        }

        /**
         * Package-private method for ColumnBuilder to add a built column.
         *
         * @param column the built KeysetColumn
         */
        void addColumn(KeysetColumn<T, ?> column) {
            columns.add(column);
        }
    }

    /**
     * Nested builder for configuring individual columns with full control.
     *
     * <p>This builder delegates to {@link KeysetColumn.Builder} but provides a fluent
     * interface that returns to the parent {@link Builder} when {@code .done()} is called.
     *
     * @param <T> the entity type
     * @param <V> the column value type (must be Comparable)
     */
    public static class ColumnBuilder<T, V extends Comparable<? super V>> {
        private final Builder<T> parent;
        private final KeysetColumn.Builder<T, V> columnBuilder;

        private ColumnBuilder(Builder<T> parent, String name, Class<V> type) {
            this.parent = parent;
            this.columnBuilder = KeysetColumn.builder(name, type);
        }

        /**
         * Sets the SQL column name (for use in WHERE and ORDER BY clauses).
         *
         * @param sqlColumnName the SQL column name
         * @return this builder
         */
        public ColumnBuilder<T, V> sqlColumn(String sqlColumnName) {
            columnBuilder.sqlColumn(sqlColumnName);
            return this;
        }

        /**
         * Sets the function to extract the value from an entity.
         *
         * @param extractor the value extractor function
         * @return this builder
         */
        public ColumnBuilder<T, V> extractor(Function<T, V> extractor) {
            columnBuilder.extractor(extractor);
            return this;
        }

        /**
         * Sets the sort direction to ascending.
         *
         * @return this builder
         */
        public ColumnBuilder<T, V> ascending() {
            columnBuilder.ascending();
            return this;
        }

        /**
         * Sets the sort direction to descending.
         *
         * @return this builder
         */
        public ColumnBuilder<T, V> descending() {
            columnBuilder.descending();
            return this;
        }

        /**
         * Sets null handling to NULLS_FIRST.
         *
         * @return this builder
         */
        public ColumnBuilder<T, V> nullsFirst() {
            columnBuilder.nullsFirst();
            return this;
        }

        /**
         * Sets null handling to NULLS_LAST.
         *
         * @return this builder
         */
        public ColumnBuilder<T, V> nullsLast() {
            columnBuilder.nullsLast();
            return this;
        }

        /**
         * Finishes this column configuration and returns to the parent builder.
         *
         * @return the parent KeysetConfig builder
         */
        public Builder<T> done() {
            parent.addColumn(columnBuilder.build());
            return parent;
        }
    }
}
