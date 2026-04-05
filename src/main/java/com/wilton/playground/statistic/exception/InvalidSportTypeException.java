package com.wilton.playground.statistic.exception;

import com.wilton.playground.common.shared.SportType;

public class InvalidSportTypeException extends RuntimeException {
    private final SportType expectedSportType;
    private final SportType actualSportType;

    public InvalidSportTypeException(SportType expectedSportType, SportType actualSportType) {
        super("Game is not a " + expectedSportType + " game, actual sport type: " + actualSportType);
        this.expectedSportType = expectedSportType;
        this.actualSportType = actualSportType;
    }

    public SportType getExpectedSportType() {
        return expectedSportType;
    }

    public SportType getActualSportType() {
        return actualSportType;
    }
}
