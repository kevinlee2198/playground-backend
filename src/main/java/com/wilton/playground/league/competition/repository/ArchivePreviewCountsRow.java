package com.wilton.playground.league.competition.repository;

public interface ArchivePreviewCountsRow {

    Long getLeagueId();

    long getGamesToCancel();

    long getUnconfirmedResults();

    long getUnreportedPastGames();
}
