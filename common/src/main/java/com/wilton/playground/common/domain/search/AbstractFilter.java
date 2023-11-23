package com.wilton.playground.common.domain.search;

import org.apache.commons.collections4.CollectionUtils;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

public abstract class AbstractFilter<E extends SearchableField> {
    private final E field;
    private final QueryOperator operator;

    protected AbstractFilter(Builder<E> builder) {
        if (builder.field == null) {
            throw new IllegalStateException("field must have value");
        } else if (builder.operator == null) {
            throw new IllegalStateException("operator must have value");
        } else if (!builder.field.getOperators().contains(builder.operator)) {
            throw new IllegalStateException("operator is not supported");
        }

        this.field = builder.field;
        this.operator = builder.operator;
    }

    public E getField() {
        return field;
    }

    public QueryOperator getOperator() {
        return operator;
    }

    public static <E extends SearchableField> Builder<E> builder() {
        return new Builder<>();
    }

    public static class Builder<E extends SearchableField> {
        E field;
        QueryOperator operator;
        Object value;
        Set<Object> values = new HashSet<>();

        public Builder<E> field(E field) {
            this.field = field;
            return this;
        }

        public Builder<E> operator(QueryOperator operator) {
            this.operator = operator;
            return this;
        }

        public Builder<E> value(Object value) {
            this.value = value;
            return this;
        }

        public Builder<E> values(Collection<?> values) {
            this.values.addAll(CollectionUtils.emptyIfNull(values));
            return this;
        }

        public AbstractFilter<E> build() {
            return QueryOperator.IN.equals(operator) ?
                    new MultipleItemFilter<>(this) :
                    new SingleItemFilter<>(this) ;
        }
    }
}
