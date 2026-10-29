package com.wilton.playground.league.competition.controller.dto;

public record StandingRowGraphQLDto(Long teamId, int rank, int wins, int losses, int gamesPlayed, Double winPct) {}
