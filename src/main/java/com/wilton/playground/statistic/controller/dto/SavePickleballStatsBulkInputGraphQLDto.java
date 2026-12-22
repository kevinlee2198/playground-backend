package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SavePickleballStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SavePickleballStatsDataGraphQLDto> stats) {}
