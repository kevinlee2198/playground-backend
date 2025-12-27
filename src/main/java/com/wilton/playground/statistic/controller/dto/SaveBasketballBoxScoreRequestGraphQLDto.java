package com.wilton.playground.statistic.controller.dto;

public record SaveBasketballBoxScoreRequestGraphQLDto(
        Long playerId,
        Long gameId,
        Integer fieldGoalsMade,
        Integer fieldGoalsAttempted,
        Integer threePointersMade,
        Integer threePointersAttempted,
        Integer twoPointersMade,
        Integer twoPointersAttempted,
        Integer freeThrowsMade,
        Integer freeThrowsAttempted,
        Integer offensiveRebounds,
        Integer defensiveRebounds,
        Integer assists,
        Integer steals,
        Integer blocks,
        Integer turnovers,
        Integer personalFouls,
        Integer points) {}
