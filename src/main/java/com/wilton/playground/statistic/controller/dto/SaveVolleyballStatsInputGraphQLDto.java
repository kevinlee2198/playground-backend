package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveVolleyballStatsInputGraphQLDto(@NotNull Long gameId, List<SaveVolleyballStatsDataGraphQLDto> stats) {}
