package com.wilton.playground.common.domain.search;

public class SingleItemFilter<E extends SearchableField> extends AbstractFilter<E> {
    private final Object value;

    public SingleItemFilter(Builder<E> builder) {
        super(builder);
        this.value = builder.value;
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

        @Override
        protected void validate() {
            super.validate();
            if (value == null) {
                throw new IllegalArgumentException("value must have value");
            }
            if (QueryOperator.IN.equals(operator)) {
                throw new IllegalArgumentException("operator cannot be " + QueryOperator.IN);
            }
        }

        public SingleItemFilter<E> build() {
            validate();
            this.value = field.getConvertingFunction().apply(value);
            return new SingleItemFilter<>(this);
        }
    }
}
