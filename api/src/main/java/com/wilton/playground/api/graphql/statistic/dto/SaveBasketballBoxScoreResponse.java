package com.wilton.playground.api.graphql.statistic.dto;

import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;

public record SaveBasketballBoxScoreResponse(
        PlayerGraphQLDto player,
        Long gameId,
        Integer defensiveRebounds,
        Integer offensiveRebounds,
        Integer totalRebounds,
        Integer assists,
        Integer steals,
        Integer blocks,
        Integer turnovers,
        Integer personalFouls,
        Integer points,
        Integer fieldGoalsMade,
        Integer fieldGoalsAttempted,
        Float fieldGoalPercentage,
        Integer threePointersMade,
        Integer threePointersAttempted,
        Float threePointerPercentage,
        Integer twoPointersMade,
        Integer twoPointersAttempted,
        Float twoPointerPercentage,
        Integer freeThrowsMade,
        Integer freeThrowsAttempted,
        Float freeThrowPercentage
) {
}
