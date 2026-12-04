package com.wilton.playground.league.competition.service.dto;

public record LeagueArchivePreview(
        int gamesToCancelCount, int unconfirmedResultCount, int unreportedPastGameCount, int activeSeasonCount) {}
