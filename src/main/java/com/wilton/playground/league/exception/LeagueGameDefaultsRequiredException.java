package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

/**
 * Thrown by {@code createLeague} when the chosen sport has a {@code *GameMetadata} variant (and is
 * therefore schedulable) but the request omitted {@code gameDefaults}. Carries the offending sport
 * plus the full set of sports that require defaults so the controller can surface a typed
 * {@code LeagueGameDefaultsRequiredError} whose {@code supportedSports} clients render without
 * hardcoding the list.
 */
public class LeagueGameDefaultsRequiredException extends RuntimeException {

    private final SportType sportType;
    private final Set<SportType> supportedSports;

    public LeagueGameDefaultsRequiredException(SportType sportType, Set<SportType> supportedSports) {
        super("League sport " + sportType + " requires gameDefaults to be provided");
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
