package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record FootballOffensiveStatsFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
