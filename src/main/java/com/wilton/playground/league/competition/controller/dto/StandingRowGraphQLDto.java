package com.wilton.playground.league.competition.controller.dto;

public record StandingRowGraphQLDto(Long teamId, int wins, int losses, int draws, int gamesPlayed, double winPct) {}
