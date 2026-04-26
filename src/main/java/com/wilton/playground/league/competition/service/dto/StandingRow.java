package com.wilton.playground.league.competition.service.dto;

/**
 * One row of {@code Season.standings}. Aggregated from confirmed {@code GameResult} rows + any
 * forfeited games. {@code winPct = wins / gamesPlayed} when {@code gamesPlayed > 0} else
 * {@code 0.0}.
 */
public record StandingRow(
        Long teamId, String teamName, int wins, int losses, int draws, int gamesPlayed, double winPct) {}
