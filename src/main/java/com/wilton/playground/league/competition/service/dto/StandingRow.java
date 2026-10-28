package com.wilton.playground.league.competition.service.dto;

/**
 * One row of {@code Season.standings}. {@code teamName} is Java-only: it feeds the display
 * tie-break and is not exposed on the GraphQL surface. {@code rank} is the standard competition
 * rank (1,2,2,4). {@code winPct = wins / gamesPlayed}, or {@code null} when
 * {@code gamesPlayed == 0}.
 */
public record StandingRow(
        Long teamId, String teamName, int rank, int wins, int losses, int gamesPlayed, Double winPct) {}
