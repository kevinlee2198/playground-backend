package com.wilton.playground.league.competition.repository;

public interface StandingsRawRow {

    Long getGameId();

    Long getSideId();

    Long getLeagueTeamId();

    boolean getForfeit();

    Long getStatedWinnerSideId();
}
