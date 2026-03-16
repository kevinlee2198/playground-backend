package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveFootballDefensiveStatsInputGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Integer> soloTackles,
        ArgumentValue<Integer> assistedTackles,
        ArgumentValue<Integer> sacks,
        ArgumentValue<Integer> tacklesForLoss,
        ArgumentValue<Integer> passesDefended,
        ArgumentValue<Integer> interceptions,
        ArgumentValue<Integer> interceptionReturnYards,
        ArgumentValue<Integer> interceptionReturnTouchdowns,
        ArgumentValue<Integer> forcedFumbles,
        ArgumentValue<Integer> fumbleRecoveries,
        ArgumentValue<Integer> fumbleReturnYards,
        ArgumentValue<Integer> fumbleReturnTouchdowns,
        ArgumentValue<Integer> safeties) {}
