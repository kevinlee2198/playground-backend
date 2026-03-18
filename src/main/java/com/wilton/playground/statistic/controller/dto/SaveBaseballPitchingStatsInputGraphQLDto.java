package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveBaseballPitchingStatsInputGraphQLDto(
        @NotNull Long playerId,
        @NotNull Long gameId,
        ArgumentValue<Float> inningsPitched,
        ArgumentValue<Integer> hitsAllowed,
        ArgumentValue<Integer> runsAllowed,
        ArgumentValue<Integer> earnedRuns,
        ArgumentValue<Integer> walks,
        ArgumentValue<Integer> strikeouts,
        ArgumentValue<Integer> homeRunsAllowed,
        ArgumentValue<Integer> hitBatsmen,
        ArgumentValue<Integer> wildPitches,
        ArgumentValue<Integer> pitchCount,
        ArgumentValue<Boolean> win,
        ArgumentValue<Boolean> loss,
        ArgumentValue<Boolean> creditedSave) {}
