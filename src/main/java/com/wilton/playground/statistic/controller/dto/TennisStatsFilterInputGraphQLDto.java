package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record TennisStatsFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
