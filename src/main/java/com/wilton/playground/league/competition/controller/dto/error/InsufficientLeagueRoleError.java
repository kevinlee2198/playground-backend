package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;

public record InsufficientLeagueRoleError(String message, Long leagueId) implements CreateScheduledGameResult {}
