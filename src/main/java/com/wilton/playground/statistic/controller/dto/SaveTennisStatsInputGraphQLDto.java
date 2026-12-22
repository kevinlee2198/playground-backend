package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveTennisStatsInputGraphQLDto(
        @NotNull Long userId,
        @NotNull Long gameId,
        ArgumentValue<Integer> aces,
        ArgumentValue<Integer> doubleFaults,
        ArgumentValue<Integer> firstServesIn,
        ArgumentValue<Integer> firstServeAttempts,
        ArgumentValue<Integer> firstServePointsWon,
        ArgumentValue<Integer> firstServePointsPlayed,
        ArgumentValue<Integer> secondServePointsWon,
        ArgumentValue<Integer> secondServePointsPlayed,
        ArgumentValue<Integer> breakPointsConverted,
        ArgumentValue<Integer> breakPointOpportunities,
        ArgumentValue<Integer> breakPointsSaved,
        ArgumentValue<Integer> breakPointsFaced,
        ArgumentValue<Integer> returnPointsWon,
        ArgumentValue<Integer> returnPointsPlayed,
        ArgumentValue<Integer> winners,
        ArgumentValue<Integer> unforcedErrors,
        ArgumentValue<Integer> totalPointsWon) {}
