package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SavePickleballStatsResponseGraphQLDto(
        List<PickleballStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
