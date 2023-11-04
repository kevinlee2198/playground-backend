package com.wilton.playground.api.search;

import com.wilton.playground.common.domain.search.AbstractFilter;
import com.wilton.playground.common.domain.search.MultipleItemFilter;
import com.wilton.playground.common.domain.search.QueryOperator;
import com.wilton.playground.common.domain.search.SearchableField;
import com.wilton.playground.common.domain.search.SingleItemFilter;

import java.util.Arrays;

public class ApiFilterToFilterConverter {
    public static <T extends Enum<T> & SearchableField> AbstractFilter<T> convert(ApiFilter source, Class<T> clazz) {
        T correspondingEnum = getCorrespondingEnum(source, clazz);
        return QueryOperator.IN.equals(source.operator()) ?
                MultipleItemFilter.<T>builder()
                        .field(correspondingEnum)
                        .operator(source.operator())
                        .values(source.values())
                        .build() :
                SingleItemFilter.<T>builder()
                        .field(correspondingEnum)
                        .operator(source.operator())
                        .value(source.value())
                        .build();
    }

    private static <T extends Enum<T> & SearchableField> T getCorrespondingEnum(ApiFilter source, Class<T> clazz) {
        return Arrays.stream(clazz.getEnumConstants())
                .filter(candidate -> candidate.getField().equalsIgnoreCase(source.field()))
                .filter(candidate -> candidate.getOperators().contains(source.operator()))
                .findAny()
                .orElseThrow(() -> new IllegalArgumentException("No supported query operation " + source.operator() + " for field " + source.field()));
    }
}
