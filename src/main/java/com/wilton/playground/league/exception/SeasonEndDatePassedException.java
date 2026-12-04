package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class SeasonEndDatePassedException extends RuntimeException {

    private final Long seasonId;
    private final LocalDate endDate;

    public SeasonEndDatePassedException(Long seasonId, LocalDate endDate) {
        super("Season " + seasonId + " ended on " + endDate + ". Extend the season's end date before reopening it.");
        this.seasonId = seasonId;
        this.endDate = endDate;
    }

    public Long getSeasonId() {
        return seasonId;
    }

    public LocalDate getEndDate() {
        return endDate;
    }
}
