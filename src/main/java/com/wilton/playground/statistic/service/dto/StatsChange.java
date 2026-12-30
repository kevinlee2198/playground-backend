package com.wilton.playground.statistic.service.dto;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record StatsChange(Long athleteId, Map<String, Object> set, List<StatIncrement> increments) {

    public StatsChange {
        set = set == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(set));
        increments = increments == null ? List.of() : List.copyOf(increments);
    }
}
