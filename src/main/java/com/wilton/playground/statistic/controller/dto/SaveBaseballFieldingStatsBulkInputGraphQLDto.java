package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBaseballFieldingStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SaveBaseballFieldingStatsDataGraphQLDto> fieldingStats) {}
