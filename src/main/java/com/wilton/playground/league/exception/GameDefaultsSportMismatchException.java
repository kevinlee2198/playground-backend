package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;

public class GameDefaultsSportMismatchException extends RuntimeException {

    private final SportType expectedSport;
    private final SportType providedSport;

    public GameDefaultsSportMismatchException(SportType expectedSport, SportType providedSport) {
        super("gameDefaults sport " + providedSport + " does not match sport " + expectedSport);
        this.expectedSport = expectedSport;
        this.providedSport = providedSport;
    }

    public SportType getExpectedSport() {
        return expectedSport;
    }

    public SportType getProvidedSport() {
        return providedSport;
    }
}
