package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveFootballSpecialTeamsStatsResponseGraphQLDto(
        List<FootballSpecialTeamsStatsGraphQLDto> stats, List<RefusedStatChangeGraphQLDto> refused) {}
