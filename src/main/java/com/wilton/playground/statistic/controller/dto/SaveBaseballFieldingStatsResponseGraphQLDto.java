package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveBaseballFieldingStatsResponseGraphQLDto(
        List<BaseballFieldingStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
