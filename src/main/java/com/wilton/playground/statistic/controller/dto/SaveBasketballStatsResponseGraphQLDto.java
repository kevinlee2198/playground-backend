package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveBasketballStatsResponseGraphQLDto(
        List<BasketballStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
