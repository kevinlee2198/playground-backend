package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record BasketballBoxScoreFilterInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
