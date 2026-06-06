package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.service.dto.StandingRow;
import java.util.List;

public interface StandingsService {

    /**
     * Computes the standings for a season. Aggregates confirmed {@code GameResult} rows and any
     * {@code FORFEITED} games via {@code GameOutcomeService}; unconfirmed and unscored games are
     * excluded. Returns one row per {@code LeagueTeam} that has played at least one
     * standings-counting game, sorted by {@code winPct} descending, then {@code teamName}
     * ascending.
     */
    List<StandingRow> standingsForSeason(Long seasonId);
}
