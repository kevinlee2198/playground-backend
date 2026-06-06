package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;

/**
 * League-side Java binding for the reused {@code GameMetadataInput @oneOf} schema input. The
 * graphql-java engine enforces {@code @oneOf} (exactly one branch non-null), so the converter just
 * picks the set branch. Defined parallel to the core {@code GameMetadataInput} DTO per the league
 * module's isolation convention (mirrors {@link SportScoreInputGraphQLDto}); the nested records map
 * the per-sport input shapes from {@code game.graphqls}.
 */
public record LeagueGameDefaultsInputGraphQLDto(
        Basketball basketball,
        Football football,
        Baseball baseball,
        Tennis tennis,
        Volleyball volleyball,
        Pickleball pickleball) {

    public record Basketball(BasketballFormat format, Integer periods) {}

    public record Football(FootballFormat format, Integer periods) {}

    public record Baseball(Integer innings) {}

    public record Tennis(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) {}

    public record Volleyball(
            VolleyballFormat format,
            Integer bestOf,
            Integer pointsPerSet,
            Integer pointsPerFinalSet,
            Boolean winByTwo) {}

    public record Pickleball(
            PickleballFormat format,
            Integer bestOf,
            Integer pointsPerGame,
            Boolean winByTwo,
            PickleballScoringType scoringType) {}
}
