package com.wilton.playground.statistic.controller.dto;

import java.util.Set;

public record GameIdsAndPlayerIdsInputGraphQLDto(Set<Long> gameIds, Set<Long> playerIds) {}
