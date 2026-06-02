package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;

/**
 * Thrown by {@code createLeague} when the {@code gameDefaults} branch selected does not match the
 * league's {@code sportType} (e.g. a BASKETBALL league with TENNIS defaults). Carries both the
 * expected and provided sports so the controller can surface a typed
 * {@code LeagueGameDefaultsSportMismatchError}.
 */
public class LeagueGameDefaultsSportMismatchException extends RuntimeException {

    private final SportType expectedSport;
    private final SportType providedSport;

    public LeagueGameDefaultsSportMismatchException(SportType expectedSport, SportType providedSport) {
        super("League gameDefaults sport " + providedSport + " does not match league sport " + expectedSport);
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
