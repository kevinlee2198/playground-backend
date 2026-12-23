package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBaseballFieldingStatsInputGraphQLDto(
        @NotNull Long gameId, List<SaveBaseballFieldingStatsDataGraphQLDto> stats) {}
