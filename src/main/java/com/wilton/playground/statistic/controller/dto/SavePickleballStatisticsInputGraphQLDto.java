package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SavePickleballStatisticsInputGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Integer> aces,
        ArgumentValue<Integer> faults,
        ArgumentValue<Integer> doubleFaults,
        ArgumentValue<Integer> pointsWon,
        ArgumentValue<Integer> winners,
        ArgumentValue<Integer> unforcedErrors,
        ArgumentValue<Integer> forcedErrors,
        ArgumentValue<Integer> dinks,
        ArgumentValue<Integer> drives,
        ArgumentValue<Integer> drops,
        ArgumentValue<Integer> lobs,
        ArgumentValue<Integer> volleys,
        ArgumentValue<Integer> overheads) {}
