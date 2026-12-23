package com.wilton.playground.integration;

import org.springframework.util.StringUtils;

enum StatsMutation {
    BASKETBALL("saveBasketballStats", "stats"),
    PICKLEBALL("savePickleballStats", "stats"),
    TENNIS("saveTennisStats", "stats"),
    VOLLEYBALL("saveVolleyballStats", "stats"),
    BASEBALL_BATTING("saveBaseballBattingStats", "battingStats"),
    BASEBALL_PITCHING("saveBaseballPitchingStats", "pitchingStats"),
    BASEBALL_FIELDING("saveBaseballFieldingStats", "fieldingStats"),
    FOOTBALL_OFFENSIVE("saveFootballOffensiveStats", "offensiveStats"),
    FOOTBALL_DEFENSIVE("saveFootballDefensiveStats", "defensiveStats"),
    FOOTBALL_SPECIAL_TEAMS("saveFootballSpecialTeamsStats", "specialTeamsStats");

    private final String field;
    private final String responseField;

    StatsMutation(String field, String responseField) {
        this.field = field;
        this.responseField = responseField;
    }

    String field() {
        return field;
    }

    String queryField() {
        return StringUtils.uncapitalize(field.substring("save".length()));
    }

    String responseField() {
        return responseField;
    }

    String responseType() {
        return Character.toUpperCase(field.charAt(0)) + field.substring(1) + "Response";
    }
}
