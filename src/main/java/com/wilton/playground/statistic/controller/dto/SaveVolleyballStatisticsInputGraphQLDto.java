package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveVolleyballStatisticsInputGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Integer> kills,
        ArgumentValue<Integer> attackErrors,
        ArgumentValue<Integer> attackAttempts,
        ArgumentValue<Integer> aces,
        ArgumentValue<Integer> serviceErrors,
        ArgumentValue<Integer> blocks,
        ArgumentValue<Integer> blockErrors,
        ArgumentValue<Integer> digs,
        ArgumentValue<Integer> receptionErrors,
        ArgumentValue<Integer> assists) {}
