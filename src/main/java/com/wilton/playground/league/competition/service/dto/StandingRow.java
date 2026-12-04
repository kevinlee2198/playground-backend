package com.wilton.playground.league.competition.service.dto;

public record StandingRow(
        Long teamId, String teamName, int rank, int wins, int losses, int gamesPlayed, Double winPct) {}
