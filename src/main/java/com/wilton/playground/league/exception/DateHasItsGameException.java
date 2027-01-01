package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RefusedException;
import java.time.LocalDate;

public class DateHasItsGameException extends RefusedException {

    public DateHasItsGameException(Long seriesId, LocalDate date) {
        super("GameSeries " + seriesId + " has its game on " + date + " already");
    }
}
