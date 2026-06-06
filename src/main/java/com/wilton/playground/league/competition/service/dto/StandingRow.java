package com.wilton.playground.league.competition.service.dto;

/**
 * One row of {@code Season.standings}. Aggregated from confirmed {@code GameResult} rows + any
 * forfeited games. {@code winPct = wins / gamesPlayed} when {@code gamesPlayed > 0} else
 * {@code 0.0}. Tied {@code winPct} ties break on {@code teamId} ascending — clients that need
 * an alphabetical fallback sort by team name should do so client-side using the {@code team}
 * field on the GraphQL surface.
 */
public record StandingRow(Long teamId, int wins, int losses, int draws, int gamesPlayed, double winPct) {}
