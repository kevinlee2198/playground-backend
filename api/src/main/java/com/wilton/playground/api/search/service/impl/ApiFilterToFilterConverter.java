package com.wilton.playground.api.search.service.impl;

import com.wilton.playground.api.search.controller.dto.ApiFilter;
import com.wilton.playground.common.domain.search.AbstractFilter;
import com.wilton.playground.common.domain.search.SearchableField;

import java.util.Arrays;

public class ApiFilterToFilterConverter {
    public static <T extends Enum<T> & SearchableField> AbstractFilter<T> convert(ApiFilter source, Class<T> clazz) {
        T correspondingEnum = getCorrespondingEnum(source, clazz);
        return AbstractFilter.<T>builder()
                .field(correspondingEnum)
                .operator(source.operator())
                .value(source.value())
                .values(source.values())
                .build();
    }

    private static <T extends Enum<T> & SearchableField> T getCorrespondingEnum(ApiFilter source, Class<T> clazz) {
        return Arrays.stream(clazz.getEnumConstants())
                .filter(candidate -> candidate.name().equalsIgnoreCase(source.field()))
                .filter(candidate -> candidate.getOperators().contains(source.operator()))
                .findAny()
                .orElseThrow(() -> new IllegalArgumentException("No supported query operation " + source.operator() + " for field " + source.field()));
    }
}
