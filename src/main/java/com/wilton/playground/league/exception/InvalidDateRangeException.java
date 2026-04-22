package com.wilton.playground.league.exception;

import java.time.LocalDate;

public class InvalidDateRangeException extends RuntimeException {

    public InvalidDateRangeException(String entity, LocalDate startDate, LocalDate endDate) {
        super(entity + " endDate (" + endDate + ") must be on or after startDate (" + startDate + ")");
    }
}
