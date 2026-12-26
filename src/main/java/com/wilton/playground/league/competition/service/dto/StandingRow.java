package com.wilton.playground.league.competition.service.dto;

public record StandingRow(
        Long teamId, String teamName, int rank, int wins, int losses, int ties, int gamesPlayed, Double winPct) {}
