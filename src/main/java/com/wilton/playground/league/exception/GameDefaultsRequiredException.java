package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

/**
 * Thrown by {@code createLeague} / {@code createGameSeries} when the request omitted
 * {@code gameDefaults}. Carries the offending sport
 * plus the full set of sports that require defaults so the controller can surface a typed
 * {@code GameDefaultsRequiredError} whose {@code supportedSports} clients render without
 * hardcoding the list.
 */
public class GameDefaultsRequiredException extends RuntimeException {

    private final SportType sportType;
    private final Set<SportType> supportedSports;

    public GameDefaultsRequiredException(SportType sportType, Set<SportType> supportedSports) {
        super("Sport " + sportType + " requires gameDefaults to be provided");
        this.sportType = sportType;
        this.supportedSports = Set.copyOf(supportedSports);
    }

    public SportType getSportType() {
        return sportType;
    }

    public Set<SportType> getSupportedSports() {
        return supportedSports;
    }
}
