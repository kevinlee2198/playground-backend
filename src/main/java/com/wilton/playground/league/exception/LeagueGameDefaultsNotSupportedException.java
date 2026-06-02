package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

/**
 * Thrown by {@code createLeague} when the chosen sport (SOFTBALL / SWIM) lacks a
 * {@code *GameMetadata} variant but the request nonetheless provided {@code gameDefaults}. Carries
 * the offending sport plus the set of sports that must omit defaults so the controller can surface
 * a typed {@code LeagueGameDefaultsNotSupportedError}.
 */
public class LeagueGameDefaultsNotSupportedException extends RuntimeException {

    private final SportType sportType;
    private final Set<SportType> unsupportedSports;

    public LeagueGameDefaultsNotSupportedException(SportType sportType, Set<SportType> unsupportedSports) {
        super("League sport " + sportType + " does not support gameDefaults");
        this.sportType = sportType;
        this.unsupportedSports = Set.copyOf(unsupportedSports);
    }

    public SportType getSportType() {
        return sportType;
    }

    public Set<SportType> getUnsupportedSports() {
        return unsupportedSports;
    }
}
