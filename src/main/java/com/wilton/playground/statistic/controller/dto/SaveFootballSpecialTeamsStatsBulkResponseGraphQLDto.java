package com.wilton.playground.statistic.controller.dto;

import java.util.List;

public record SaveFootballSpecialTeamsStatsBulkResponseGraphQLDto(
        List<FootballSpecialTeamsStatsGraphQLDto> specialTeamsStats) {}
