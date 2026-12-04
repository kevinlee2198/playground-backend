package com.wilton.playground.league.competition.controller.dto;

public record SportScoreInputGraphQLDto(
        TeamScoresInputGraphQLDto basketball,
        TeamScoresInputGraphQLDto football,
        TeamScoresInputGraphQLDto baseball,
        TeamScoresInputGraphQLDto tennis,
        TeamScoresInputGraphQLDto volleyball,
        TeamScoresInputGraphQLDto pickleball) {}
