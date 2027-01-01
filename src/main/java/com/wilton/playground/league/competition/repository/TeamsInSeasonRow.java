package com.wilton.playground.league.competition.repository;

public interface TeamsInSeasonRow {

    Long getSeasonId();

    /** Null for the teams that stand in no division. */
    Long getDivisionId();

    long getTeams();
}
