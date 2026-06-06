package com.wilton.playground.league.competition.controller.dto;

/**
 * GraphQL {@code @oneOf} input — exactly one field must be set, matching the game's sport. The
 * graphql-java engine enforces the {@code @oneOf} constraint, so any non-null field count other
 * than 1 is rejected before reaching the resolver.
 */
public record SportScoreInputGraphQLDto(
        TeamScoresInputGraphQLDto basketball,
        TeamScoresInputGraphQLDto football,
        TeamScoresInputGraphQLDto baseball,
        TeamScoresInputGraphQLDto tennis,
        TeamScoresInputGraphQLDto volleyball,
        TeamScoresInputGraphQLDto pickleball) {}
