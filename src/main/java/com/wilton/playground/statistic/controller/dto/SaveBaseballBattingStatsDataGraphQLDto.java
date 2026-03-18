package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record SaveBaseballBattingStatsDataGraphQLDto(
        @NotNull Long playerId,
        ArgumentValue<Integer> atBats,
        ArgumentValue<Integer> runs,
        ArgumentValue<Integer> hits,
        ArgumentValue<Integer> doubles,
        ArgumentValue<Integer> triples,
        ArgumentValue<Integer> homeRuns,
        ArgumentValue<Integer> rbi,
        ArgumentValue<Integer> walks,
        ArgumentValue<Integer> strikeouts,
        ArgumentValue<Integer> stolenBases,
        ArgumentValue<Integer> caughtStealing,
        ArgumentValue<Integer> hitByPitch,
        ArgumentValue<Integer> sacrifices) {}
