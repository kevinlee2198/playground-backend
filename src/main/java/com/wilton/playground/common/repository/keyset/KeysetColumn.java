package com.wilton.playground.common.repository.keyset;

import java.util.function.Function;
import org.springframework.data.domain.Sort;

public record KeysetColumn<T, V extends Comparable<? super V>>(
        String columnName,
        String sqlColumnName,
        Function<T, V> valueExtractor,
        Sort.Direction direction,
        Class<V> valueType,
        NullHandling nullHandling) {
    public enum NullHandling {
        NULLS_FIRST,

        NULLS_LAST
    }

    public static <T, V extends Comparable<? super V>> Builder<T, V> builder(String columnName, Class<V> valueType) {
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
            this.sqlColumnName = columnName;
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
            if (nullHandling == null) {
                nullHandling = direction == Sort.Direction.DESC ? NullHandling.NULLS_FIRST : NullHandling.NULLS_LAST;
            }
            return new KeysetColumn<>(columnName, sqlColumnName, valueExtractor, direction, valueType, nullHandling);
        }
    }

    public Object extractValue(T entity) {
        return valueExtractor.apply(entity);
    }

    public String getComparisonOperator() {
        return direction == Sort.Direction.DESC ? "<" : ">";
    }

    public String getOrderByClause() {
        String nullsClause =
                switch (nullHandling) {
                    case NULLS_FIRST -> " NULLS FIRST";
                    case NULLS_LAST -> " NULLS LAST";
                };
        return sqlColumnName + " " + direction.name() + nullsClause;
    }
}
