package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;

public record SeasonNotFoundError(String message, Long seasonId) implements CreateScheduledGameResult {}
