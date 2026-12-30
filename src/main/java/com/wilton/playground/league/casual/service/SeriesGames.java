package com.wilton.playground.league.casual.service;

import java.util.List;

/** The games that a series has two weeks ahead. */
public interface SeriesGames {

    /**
     * Makes the games that are missing on the series' dates from today to two weeks from now, both in its time zone,
     * whose start is still ahead. A date that has a game keeps it, also when that game was cancelled or moved. Makes
     * nothing for an archived group. Locks the group and then the series.
     */
    void makeAhead(Long seriesId);

    /** The series that may still have dates, in ascending id order. */
    List<Long> findIdsOfRunningSeries();
}
