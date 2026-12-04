package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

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
