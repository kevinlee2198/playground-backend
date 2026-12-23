package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBasketballStatsInputGraphQLDto(@NotNull Long gameId, List<SaveBasketballStatsDataGraphQLDto> stats) {}
