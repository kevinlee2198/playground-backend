package com.wilton.playground.api.graphql.query.converter;

import com.wilton.playground.api.graphql.query.dto.ApiFilter;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.domain.search.SearchableField;

import java.util.Collection;

public class ApiFilterToFilterConverter {
    public static <T extends Enum<T> & SearchableField> AbstractFilter<T> convert(ApiFilter source) {
        AbstractFilter.Builder<T> builder = AbstractFilter.<T>builder()
                .field((T) source.field())
                .operator(source.operator());
        if (source.value() instanceof Collection) {
            return builder
                    .values((Collection<?>) source.value())
                    .build();
        } else {
            return builder
                    .value(source.value())
                    .build();
        }
    }
}
