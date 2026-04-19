package com.wilton.playground.league.competition.repository;

public interface StandingsRawRow {

    Long getGameId();

    String getGameStatus();

    Long getTeamInstanceId();

    Long getSourceTeamId();

    Long getForfeitWinnerTeamInstanceId();
}
