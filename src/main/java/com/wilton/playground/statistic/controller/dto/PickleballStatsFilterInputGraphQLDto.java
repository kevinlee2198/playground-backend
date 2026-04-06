package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record PickleballStatsFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
