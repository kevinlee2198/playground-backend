package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SaveFootballOffensiveStatsBulkInputGraphQLDto(
        @NotNull Long gameId, @Size(min = 1, max = 50) List<SaveFootballOffensiveStatsDataGraphQLDto> offensiveStats) {}
