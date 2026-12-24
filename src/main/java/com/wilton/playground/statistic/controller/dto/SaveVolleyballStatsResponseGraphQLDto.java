package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveVolleyballStatsResponseGraphQLDto(
        List<VolleyballStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
