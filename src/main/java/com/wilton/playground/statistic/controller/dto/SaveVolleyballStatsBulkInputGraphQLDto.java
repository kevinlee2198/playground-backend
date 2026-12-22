package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveVolleyballStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SaveVolleyballStatsDataGraphQLDto> stats) {}
