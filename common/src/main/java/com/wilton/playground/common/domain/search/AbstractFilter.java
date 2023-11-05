package com.wilton.playground.common.domain.search;

public abstract class AbstractFilter<E extends SearchableField> {
    private final E field;
    private final QueryOperator operator;

    protected AbstractFilter(Builder<?, E> builder) {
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

    protected static abstract class Builder<T extends Builder<T, E>, E extends SearchableField> {
        protected E field;
        protected QueryOperator operator;

        protected abstract T self();

        public T field(E field) {
            this.field = field;
            return self();
        }

        public T operator(QueryOperator operator) {
            this.operator = operator;
            return self();
        }
    }
}
