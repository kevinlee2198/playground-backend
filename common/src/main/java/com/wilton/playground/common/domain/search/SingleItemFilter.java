package com.wilton.playground.common.domain.search;

public class SingleItemFilter<E extends SearchableField> extends AbstractFilter<E> {
    private final Object value;

    SingleItemFilter(Builder<E> builder) {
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
}
