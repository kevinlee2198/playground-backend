package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SavePickleballStatsInputGraphQLDto(@NotNull Long gameId, List<SavePickleballStatsDataGraphQLDto> stats) {}
