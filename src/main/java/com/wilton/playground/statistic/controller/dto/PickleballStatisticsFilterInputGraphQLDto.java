package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record PickleballStatisticsFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
