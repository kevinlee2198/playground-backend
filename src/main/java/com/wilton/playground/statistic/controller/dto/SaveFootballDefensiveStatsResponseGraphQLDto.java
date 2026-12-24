package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveFootballDefensiveStatsResponseGraphQLDto(
        List<FootballDefensiveStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
