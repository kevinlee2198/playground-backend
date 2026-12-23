package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveFootballDefensiveStatsInputGraphQLDto(
        @NotNull Long gameId, List<SaveFootballDefensiveStatsDataGraphQLDto> stats) {}
