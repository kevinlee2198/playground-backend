package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.InputException;
import java.time.LocalDate;

public class InvalidDateRangeException extends InputException {

    public InvalidDateRangeException(String entity, LocalDate startDate, LocalDate endDate) {
        super(entity + " endDate (" + endDate + ") must be on or after startDate (" + startDate + ")");
    }
}
