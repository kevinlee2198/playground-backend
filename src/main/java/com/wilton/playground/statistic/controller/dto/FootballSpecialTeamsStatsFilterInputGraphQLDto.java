package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;

public record FootballSpecialTeamsStatsFilterInputGraphQLDto(
        Set<Long> gameIds,
        Set<Long> userIds,
        @Size(max = 20) Set<@Size(max = 22) String> shareTokens) {}
