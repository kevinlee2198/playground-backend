package com.wilton.playground.common.domain.search;

public class SingleItemFilter<E extends SearchableField> extends AbstractFilter<E> {
    private final Object value;

    public SingleItemFilter(Builder<E> builder) {
        super(builder);
        if (builder.value == null) {
            throw new IllegalStateException("value must have value");
        } else if (QueryOperator.IN.equals(builder.operator)) {
            throw new IllegalStateException("operator cannot be " + QueryOperator.IN);
        }
        try {
            this.value = getField().getConvertingFunction().apply(builder.value);
        } catch (Exception e) {
            throw new IllegalStateException("value " + builder.value + " is not right for " + builder.field.getField());
        }
    }

    public Object getValue() {
        return this.value;
    }

    public static <E extends SearchableField> Builder<E> builder() {
        return new Builder<>();
    }

    public static class Builder<E extends SearchableField> extends AbstractFilter.Builder<Builder<E>, E> {
        private Object value;

        private Builder() {
        }

        public Builder<E> value(Object value) {
            this.value = value;
            return self();
        }

        @Override
        protected Builder<E> self() {
            return this;
        }

        public SingleItemFilter<E> build() {
            return new SingleItemFilter<>(this);
        }
    }
}
