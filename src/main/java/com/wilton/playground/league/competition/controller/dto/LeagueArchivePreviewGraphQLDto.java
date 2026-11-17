package com.wilton.playground.league.competition.controller.dto;

public record LeagueArchivePreviewGraphQLDto(
        int gamesToCancelCount, int unconfirmedResultCount, int unreportedPastGameCount, int activeSeasonCount) {}
