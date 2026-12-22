package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveTennisStatsBulkInputGraphQLDto(@NotNull Long gameId, List<SaveTennisStatsDataGraphQLDto> stats) {}
