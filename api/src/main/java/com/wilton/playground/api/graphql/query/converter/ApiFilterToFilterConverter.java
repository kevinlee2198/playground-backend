package com.wilton.playground.api.graphql.query.converter;

import com.wilton.playground.api.graphql.query.dto.ApiFilter;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.domain.search.SearchableField;

import java.util.Arrays;
import java.util.Collection;

public class ApiFilterToFilterConverter {
    public static <T extends Enum<T> & SearchableField> AbstractFilter<T> convert(ApiFilter source, Class<T> clazz) {
        T correspondingEnum = getCorrespondingEnum(source, clazz);

        AbstractFilter.Builder<T> builder = AbstractFilter.<T>builder()
                .field(correspondingEnum)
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

    private static <T extends Enum<T> & SearchableField> T getCorrespondingEnum(ApiFilter source, Class<T> clazz) {
        return Arrays.stream(clazz.getEnumConstants())
                .filter(candidate -> candidate.name().equalsIgnoreCase(source.field()))
                .filter(candidate -> candidate.getOperators().contains(source.operator()))
                .findAny()
                .orElseThrow(() -> new IllegalArgumentException("No supported query operation " + source.operator() + " for field " + source.field()));
    }
}
