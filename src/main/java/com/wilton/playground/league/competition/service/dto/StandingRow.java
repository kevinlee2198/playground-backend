package com.wilton.playground.league.competition.service.dto;

public record StandingRow(
        Long teamId,
        int rank,
        int wins,
        int losses,
        int ties,
        int gamesPlayed,
        Double winPct,
        Integer points,
        int scoreFor,
        int scoreAgainst,
        AheadBy aheadBy) {

    public StandingRow withAheadBy(AheadBy reason) {
        return new StandingRow(
                teamId, rank, wins, losses, ties, gamesPlayed, winPct, points, scoreFor, scoreAgainst, reason);
    }
}
