package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;

public record LeagueArchivedError(String message, Long leagueId) implements CreateScheduledGameResult {}
