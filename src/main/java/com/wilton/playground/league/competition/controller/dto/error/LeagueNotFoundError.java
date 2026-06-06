package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;

public record LeagueNotFoundError(String message, Long leagueId) implements CreateScheduledGameResult {}
