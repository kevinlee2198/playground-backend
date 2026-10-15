package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

/**
 * Thrown by {@code createLeague} / {@code createGameSeries} when the request omitted
 * {@code gameDefaults}, or when the chosen sport has no game-defaults support at all. Carries the
 * offending sport plus the full set of sports that carry defaults so the controller can surface a
 * typed {@code GameDefaultsRequiredError} whose {@code supportedSports} clients render without
 * hardcoding the list.
 */
public class GameDefaultsRequiredException extends RuntimeException {

    private final SportType sportType;
    private final Set<SportType> supportedSports;

    public GameDefaultsRequiredException(SportType sportType, Set<SportType> supportedSports) {
        this("Sport " + sportType + " requires gameDefaults to be provided", sportType, supportedSports);
    }

    public static GameDefaultsRequiredException unsupportedSport(SportType sportType, Set<SportType> supportedSports) {
        return new GameDefaultsRequiredException(
                "Sport " + sportType + " has no game defaults support; supported sports: "
                        + supportedSports.stream().sorted().toList(),
                sportType,
                supportedSports);
    }

    private GameDefaultsRequiredException(String message, SportType sportType, Set<SportType> supportedSports) {
        super(message);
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
