package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveBaseballBattingStatsResponseGraphQLDto(
        List<BaseballBattingStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
