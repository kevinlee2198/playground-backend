package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;
import java.time.LocalDate;

public class SeasonEndDatePassedException extends RefusedException {

    public SeasonEndDatePassedException(Long seasonId, LocalDate endDate) {
        super("Season " + seasonId + " ended on " + endDate);
    }
}
