package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveTennisStatsResponseGraphQLDto(
        List<TennisStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
