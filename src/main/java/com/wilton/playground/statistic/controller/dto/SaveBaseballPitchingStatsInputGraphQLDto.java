package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBaseballPitchingStatsInputGraphQLDto(
        @NotNull Long gameId, List<SaveBaseballPitchingStatsDataGraphQLDto> stats) {}
