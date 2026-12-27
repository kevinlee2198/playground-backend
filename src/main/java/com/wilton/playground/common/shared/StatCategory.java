package com.wilton.playground.common.shared;

import java.util.Arrays;
import java.util.List;

public enum StatCategory {
    BASKETBALL(SportType.BASKETBALL, "basketball"),
    PICKLEBALL(SportType.PICKLEBALL, "pickleball"),
    TENNIS(SportType.TENNIS, "tennis"),
    VOLLEYBALL(SportType.VOLLEYBALL, "volleyball"),
    SOCCER(SportType.SOCCER, "soccer"),
    BASEBALL_BATTING(SportType.BASEBALL, "baseballBatting"),
    BASEBALL_PITCHING(SportType.BASEBALL, "baseballPitching"),
    BASEBALL_FIELDING(SportType.BASEBALL, "baseballFielding"),
    FOOTBALL_OFFENSIVE(SportType.FOOTBALL, "footballOffensive"),
    FOOTBALL_DEFENSIVE(SportType.FOOTBALL, "footballDefensive"),
    FOOTBALL_SPECIAL_TEAMS(SportType.FOOTBALL, "footballSpecialTeams");

    private final SportType sportType;
    private final String fieldName;

    StatCategory(SportType sportType, String fieldName) {
        this.sportType = sportType;
        this.fieldName = fieldName;
    }

    public SportType sportType() {
        return sportType;
    }

    public String fieldName() {
        return fieldName;
    }

    public static List<StatCategory> of(SportType sportType) {
        return Arrays.stream(values())
                .filter(category -> category.sportType == sportType)
                .toList();
    }
}
