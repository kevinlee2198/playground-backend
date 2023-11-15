package com.wilton.playground.common.domain.search;

import org.apache.commons.collections4.CollectionUtils;

import java.util.Set;
import java.util.stream.Collectors;

public class MultipleItemFilter<E extends SearchableField> extends AbstractFilter<E> {
    private final Set<Object> values;

    MultipleItemFilter(Builder<E> builder) {
        super(builder);
        if (CollectionUtils.isEmpty(builder.values)) {
            throw new IllegalStateException("values must have values");
        } else if (!QueryOperator.IN.equals(builder.operator)) {
            throw new IllegalStateException("operator must be " + QueryOperator.IN);
        }
        try {
            this.values = builder.values.stream()
                    .map(value -> getField().getConvertingFunction().apply(value))
                    .collect(Collectors.toSet());
        } catch (Exception e) {
            throw new IllegalStateException("illegal value for field " + builder.field.getField());
        }
    }

    public Set<Object> getValues() {
        return values;
    }
}
