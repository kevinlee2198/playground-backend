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
 * <p>This record encapsulates all the information needed to:
 * <ul>
 *   <li>Extract values from entities to build cursors</li>
 *   <li>Generate SQL WHERE clauses for pagination</li>
 *   <li>Generate SQL ORDER BY clauses with proper null handling</li>
 * </ul>
 *
 * <p>Example usage:
 * <pre>{@code
 * KeysetColumn<User, Double> scoreColumn = KeysetColumn
 *     .<User, Double>builder("score", Double.class)
 *     .sqlColumn("similarity_score")
 *     .extractor(User::getScore)
 *     .descending()
 *     .build();
 * }</pre>
 *
 * @param <T> the entity type
 * @param <V> the column value type (must be Comparable)
 * @param columnName the logical column name (used in cursor serialization)
 * @param sqlColumnName the SQL column name (used in WHERE and ORDER BY clauses)
 * @param valueExtractor function to extract the value from an entity
 * @param direction the sort direction (ASC or DESC)
 * @param valueType the class of the value type
 * @param nullHandling how to handle NULL values in this column
 */
public record KeysetColumn<T, V extends Comparable<? super V>>(
        String columnName,
        String sqlColumnName,
        Function<T, V> valueExtractor,
        Sort.Direction direction,
        Class<V> valueType,
        NullHandling nullHandling) {
    /**
     * How to handle NULL values in this column.
     *
     * <p>PostgreSQL default behavior:
     * <ul>
     *   <li>NULLS_FIRST for DESC ordering</li>
     *   <li>NULLS_LAST for ASC ordering</li>
     * </ul>
     */
    public enum NullHandling {
        /**
         * NULLs sort first (PostgreSQL default for DESC).
         */
        NULLS_FIRST,

        /**
         * NULLs sort last (PostgreSQL default for ASC).
         */
        NULLS_LAST
    }

    /**
     * Creates a builder for a keyset column.
     *
     * @param <T> the entity type
     * @param <V> the column value type (must be Comparable)
     * @param columnName the logical column name
     * @param valueType the class of the value type
     * @return a new builder instance
     */
    public static <T, V extends Comparable<? super V>> Builder<T, V> builder(String columnName, Class<V> valueType) {
        return new Builder<>(columnName, valueType);
    }

    /**
     * Fluent builder for constructing KeysetColumn instances.
     *
     * @param <T> the entity type
     * @param <V> the column value type
     */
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

        /**
         * Sets the SQL column name (for use in WHERE and ORDER BY clauses).
         * If not specified, defaults to the logical column name.
         *
         * @param sqlColumnName the SQL column name
         * @return this builder
         */
        public Builder<T, V> sqlColumn(String sqlColumnName) {
            this.sqlColumnName = sqlColumnName;
            return this;
        }

        /**
         * Sets the function to extract the value from an entity.
         *
         * @param extractor the value extractor function
         * @return this builder
         */
        public Builder<T, V> extractor(Function<T, V> extractor) {
            this.valueExtractor = extractor;
            return this;
        }

        /**
         * Sets the sort direction.
         *
         * @param direction the sort direction
         * @return this builder
         */
        public Builder<T, V> direction(Sort.Direction direction) {
            this.direction = direction;
            return this;
        }

        /**
         * Sets the sort direction to ascending.
         *
         * @return this builder
         */
        public Builder<T, V> ascending() {
            this.direction = Sort.Direction.ASC;
            return this;
        }

        /**
         * Sets the sort direction to descending.
         *
         * @return this builder
         */
        public Builder<T, V> descending() {
            this.direction = Sort.Direction.DESC;
            return this;
        }

        /**
         * Sets null handling to NULLS_FIRST.
         *
         * @return this builder
         */
        public Builder<T, V> nullsFirst() {
            this.nullHandling = NullHandling.NULLS_FIRST;
            return this;
        }

        /**
         * Sets null handling to NULLS_LAST.
         *
         * @return this builder
         */
        public Builder<T, V> nullsLast() {
            this.nullHandling = NullHandling.NULLS_LAST;
            return this;
        }

        /**
         * Builds the KeysetColumn instance.
         *
         * @return a new KeysetColumn
         * @throws IllegalStateException if value extractor is not set
         */
        public KeysetColumn<T, V> build() {
            if (valueExtractor == null) {
                throw new IllegalStateException("Value extractor is required");
            }
            // Default null handling based on direction (PostgreSQL behavior)
            if (nullHandling == null) {
                nullHandling = direction == Sort.Direction.DESC ? NullHandling.NULLS_FIRST : NullHandling.NULLS_LAST;
            }
            return new KeysetColumn<>(columnName, sqlColumnName, valueExtractor, direction, valueType, nullHandling);
        }
    }

    /**
     * Extracts the value from an entity and returns it as Object for the cursor map.
     *
     * @param entity the entity to extract the value from
     * @return the extracted value, or null if the value is null
     */
    public Object extractValue(T entity) {
        return valueExtractor.apply(entity);
    }

    /**
     * Returns the comparison operator based on sort direction.
     * For "seek after" semantics (forward pagination):
     * <ul>
     *   <li>DESC: we want values LESS than the cursor (older/smaller)</li>
     *   <li>ASC: we want values GREATER than the cursor (newer/larger)</li>
     * </ul>
     *
     * @return "&lt;" for DESC, "&gt;" for ASC
     */
    public String getComparisonOperator() {
        return direction == Sort.Direction.DESC ? "<" : ">";
    }

    /**
     * Returns the SQL ORDER BY clause fragment for this column.
     *
     * <p>Example outputs:
     * <ul>
     *   <li>"similarity_score DESC NULLS FIRST"</li>
     *   <li>"id ASC NULLS LAST"</li>
     * </ul>
     *
     * @return the ORDER BY clause fragment
     */
    public String getOrderByClause() {
        String nullsClause =
                switch (nullHandling) {
                    case NULLS_FIRST -> " NULLS FIRST";
                    case NULLS_LAST -> " NULLS LAST";
                };
        return sqlColumnName + " " + direction.name() + nullsClause;
    }
}
