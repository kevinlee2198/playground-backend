package com.wilton.playground.statistic.service.dto;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record StatsChange(
        Long userId, Map<String, Object> set, List<StatIncrement> increments, Map<String, Object> expect) {

    public StatsChange {
        set = copyOf(set);
        increments = increments == null ? List.of() : List.copyOf(increments);
        expect = copyOf(expect);
    }

    private static Map<String, Object> copyOf(Map<String, Object> values) {
        return values == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
