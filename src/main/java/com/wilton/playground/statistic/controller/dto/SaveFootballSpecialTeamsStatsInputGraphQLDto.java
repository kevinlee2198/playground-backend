package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveFootballSpecialTeamsStatsInputGraphQLDto(
        @NotNull Long gameId, List<SaveFootballSpecialTeamsStatsDataGraphQLDto> stats) {}
