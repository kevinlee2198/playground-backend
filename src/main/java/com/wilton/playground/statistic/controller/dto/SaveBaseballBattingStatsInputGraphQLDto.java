package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBaseballBattingStatsInputGraphQLDto(
        @NotNull Long gameId, List<SaveBaseballBattingStatsDataGraphQLDto> stats) {}
