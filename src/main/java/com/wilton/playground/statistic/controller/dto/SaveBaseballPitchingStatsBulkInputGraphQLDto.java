package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record SaveBaseballPitchingStatsBulkInputGraphQLDto(
        @NotNull Long gameId, List<SaveBaseballPitchingStatsDataGraphQLDto> pitchingStats) {}
