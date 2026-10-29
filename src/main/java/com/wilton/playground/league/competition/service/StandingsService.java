package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.List;

public interface StandingsService {

    /**
     * Computes the standings for a season. Returns one row for every non-archived
     * {@code LeagueTeam} (0-0 teams included, {@code winPct} null) plus archived teams with at
     * least one counting game. Counting games are confirmed {@code GameResult} rows, whose winner
     * is derived from the current team scores via {@code GameOutcomeService} (so manager
     * corrections show immediately), and {@code FORFEITED} games, which use the stored forfeit
     * winner. A forfeit with no result row and a confirmed game with tied scores are excluded and
     * logged. Rows are ordered by {@code winPct} descending (nulls last), wins descending, losses
     * ascending, then team name (case-insensitive) and id; {@code rank} is the standard
     * competition rank, shared iff (winPct, wins, losses) are equal.
     */
    List<StandingRow> standingsForSeason(Long seasonId);
}
