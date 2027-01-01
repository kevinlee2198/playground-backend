package com.wilton.playground.league.competition.repository;

public interface ComingGamesInSeasonRow {

    Long getSeasonId();

    /** The division both teams stand in. Null for the games of teams that do not stand in one division. */
    Long getDivisionId();
}
