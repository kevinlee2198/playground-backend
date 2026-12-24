package com.wilton.playground.statistic.service.dto;

import java.util.List;
import java.util.UUID;

public record StatsSaveRequest(Long gameId, UUID requestId, List<StatsChange> changes) {

    public StatsSaveRequest {
        changes = List.copyOf(changes);
    }
}
