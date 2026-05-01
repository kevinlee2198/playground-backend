package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;

public record LeagueTeamNotFoundError(String message, Long teamId) implements CreateScheduledGameResult {}
