package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;

/**
 * Thrown by {@code createLeague} / {@code createGameSeries} / {@code updateGameSeries} when the
 * {@code gameDefaults} branch selected does not match the target's {@code sportType} (e.g. a
 * BASKETBALL league with TENNIS defaults). Carries both the
 * expected and provided sports so the controller can surface a typed
 * {@code GameDefaultsSportMismatchError}.
 */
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
