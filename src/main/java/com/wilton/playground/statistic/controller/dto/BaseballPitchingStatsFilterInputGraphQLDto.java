package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record BaseballPitchingStatsFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
