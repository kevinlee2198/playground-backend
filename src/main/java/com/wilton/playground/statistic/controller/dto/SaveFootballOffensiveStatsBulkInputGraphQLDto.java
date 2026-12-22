package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveFootballOffensiveStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SaveFootballOffensiveStatsDataGraphQLDto> offensiveStats) {}
