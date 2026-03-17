package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveBaseballFieldingStatsInputGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Integer> putouts,
        ArgumentValue<Integer> assists,
        ArgumentValue<Integer> errors) {}
