package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveBasketballBoxScoreRequestGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Integer> threePointersMade,
        ArgumentValue<Integer> threePointersAttempted,
        ArgumentValue<Integer> twoPointersMade,
        ArgumentValue<Integer> twoPointersAttempted,
        ArgumentValue<Integer> freeThrowsMade,
        ArgumentValue<Integer> freeThrowsAttempted,
        ArgumentValue<Integer> offensiveRebounds,
        ArgumentValue<Integer> defensiveRebounds,
        ArgumentValue<Integer> assists,
        ArgumentValue<Integer> steals,
        ArgumentValue<Integer> blocks,
        ArgumentValue<Integer> turnovers,
        ArgumentValue<Integer> personalFouls,
        ArgumentValue<Integer> points) {}
