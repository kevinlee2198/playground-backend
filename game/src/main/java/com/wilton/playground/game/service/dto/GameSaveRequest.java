package com.wilton.playground.game.service.dto;

import com.wilton.playground.common.game.SportType;

import java.time.Instant;
import java.util.Set;

public record GameSaveRequest(
        Long id,
        Instant startDate,
        Instant endDate,
        SportType sportType,
        Set<TeamInstanceSaveRequest> teamInstanceSaveRequests
) {
}
