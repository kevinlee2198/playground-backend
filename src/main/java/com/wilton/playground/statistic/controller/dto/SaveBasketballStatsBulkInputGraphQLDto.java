package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBasketballStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SaveBasketballStatsDataGraphQLDto> stats) {}
