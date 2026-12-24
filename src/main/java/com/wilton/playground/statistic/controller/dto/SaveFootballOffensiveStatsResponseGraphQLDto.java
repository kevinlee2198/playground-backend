package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveFootballOffensiveStatsResponseGraphQLDto(
        List<FootballOffensiveStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
