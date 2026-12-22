package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveFootballSpecialTeamsStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SaveFootballSpecialTeamsStatsDataGraphQLDto> specialTeamsStats) {}
