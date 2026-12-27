package com.wilton.playground.integration;

import org.springframework.util.StringUtils;

enum StatsMutation {
    BASKETBALL("saveBasketballStats"),
    PICKLEBALL("savePickleballStats"),
    TENNIS("saveTennisStats"),
    VOLLEYBALL("saveVolleyballStats"),
    SOCCER("saveSoccerStats"),
    BASEBALL_BATTING("saveBaseballBattingStats"),
    BASEBALL_PITCHING("saveBaseballPitchingStats"),
    BASEBALL_FIELDING("saveBaseballFieldingStats"),
    FOOTBALL_OFFENSIVE("saveFootballOffensiveStats"),
    FOOTBALL_DEFENSIVE("saveFootballDefensiveStats"),
    FOOTBALL_SPECIAL_TEAMS("saveFootballSpecialTeamsStats");

    private final String field;

    StatsMutation(String field) {
        this.field = field;
    }

    String field() {
        return field;
    }

    String queryField() {
        return StringUtils.uncapitalize(field.substring("save".length()));
    }

    String responseType() {
        return Character.toUpperCase(field.charAt(0)) + field.substring(1) + "Response";
    }
}
