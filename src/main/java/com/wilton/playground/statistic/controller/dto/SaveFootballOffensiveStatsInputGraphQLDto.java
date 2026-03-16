package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveFootballOffensiveStatsInputGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Integer> completions,
        ArgumentValue<Integer> passAttempts,
        ArgumentValue<Integer> passingYards,
        ArgumentValue<Integer> passingTouchdowns,
        ArgumentValue<Integer> interceptionsThrown,
        ArgumentValue<Integer> sacksTaken,
        ArgumentValue<Integer> sackYardsLost,
        ArgumentValue<Integer> rushAttempts,
        ArgumentValue<Integer> rushingYards,
        ArgumentValue<Integer> rushingTouchdowns,
        ArgumentValue<Integer> fumbles,
        ArgumentValue<Integer> fumblesLost,
        ArgumentValue<Integer> receptions,
        ArgumentValue<Integer> targets,
        ArgumentValue<Integer> receivingYards,
        ArgumentValue<Integer> receivingTouchdowns) {}
