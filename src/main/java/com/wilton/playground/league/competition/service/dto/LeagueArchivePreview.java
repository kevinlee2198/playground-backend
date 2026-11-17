package com.wilton.playground.league.competition.service.dto;

/** What archiving a league would cancel now, and what it would leave unfinished. No game is counted twice. */
public record LeagueArchivePreview(
        int gamesToCancelCount, int unconfirmedResultCount, int unreportedPastGameCount, int activeSeasonCount) {}
