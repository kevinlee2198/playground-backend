package com.wilton.playground.statistic.service.dto;

import java.util.List;

public record StatsSaveResult<T>(List<T> rows, List<RefusedStatChange> refused) {

    public StatsSaveResult {
        rows = List.copyOf(rows);
        refused = List.copyOf(refused);
    }
}
