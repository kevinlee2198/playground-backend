package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveFootballSpecialTeamsStatsDataGraphQLDto(
        @NotNull Long playerId,
        ArgumentValue<Integer> fieldGoalsMade,
        ArgumentValue<Integer> fieldGoalsAttempted,
        ArgumentValue<Integer> longestFieldGoal,
        ArgumentValue<Integer> extraPointsMade,
        ArgumentValue<Integer> extraPointsAttempted,
        ArgumentValue<Integer> punts,
        ArgumentValue<Integer> puntYards,
        ArgumentValue<Integer> longestPunt,
        ArgumentValue<Integer> puntReturns,
        ArgumentValue<Integer> puntReturnYards,
        ArgumentValue<Integer> puntReturnTouchdowns,
        ArgumentValue<Integer> kickReturns,
        ArgumentValue<Integer> kickReturnYards,
        ArgumentValue<Integer> kickReturnTouchdowns) {}
