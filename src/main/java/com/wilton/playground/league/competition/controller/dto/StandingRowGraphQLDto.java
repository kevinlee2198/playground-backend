package com.wilton.playground.league.competition.controller.dto;

public record StandingRowGraphQLDto(
        Long teamId, int rank, int wins, int losses, int ties, int gamesPlayed, Double winPct) {}
