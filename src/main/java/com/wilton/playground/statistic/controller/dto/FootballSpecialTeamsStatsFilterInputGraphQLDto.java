package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record FootballSpecialTeamsStatsFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
