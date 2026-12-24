package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveBaseballPitchingStatsResponseGraphQLDto(
        List<BaseballPitchingStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
