package com.wilton.playground.common.domain.search;

import org.springframework.util.CollectionUtils;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

public class MultipleItemFilter<E extends SearchableField> extends AbstractFilter<E> {
    private final Set<Object> values;

    private MultipleItemFilter(Builder<E> builder) {
        super(builder);
        this.values = builder.values;
    }

    public Set<Object> getValues() {
        return values;
    }

    public static <E extends SearchableField> Builder<E> builder() {
        return new Builder<>();
    }

    public static class Builder<E extends SearchableField> extends AbstractFilter.Builder<Builder<E>, E> {
        private Set<Object> values = new HashSet<>();

        private Builder() {
        }

        public Builder<E> values(Collection<?> values) {
            this.values.addAll(values);
            return self();
        }

        @Override
        protected Builder<E> self() {
            return this;
        }

        @Override
        protected void validate() {
            super.validate();
            if (CollectionUtils.isEmpty(values)) {
                throw new IllegalArgumentException("values must have values");
            }
            if (!QueryOperator.IN.equals(operator)) {
                throw new IllegalArgumentException("operator must be " + QueryOperator.IN);
            }
        }

        public MultipleItemFilter<E> build() {
            validate();
            values = values.stream()
                    .map(value -> field.getConvertingFunction().apply(value))
                    .collect(Collectors.toSet());
            return new MultipleItemFilter<>(this);
        }
    }
}
