package com.wilton.playground.integration;

import org.springframework.util.StringUtils;

enum StatsMutation {
    BASKETBALL("saveBasketballStatsBulk", "stats"),
    PICKLEBALL("savePickleballStatsBulk", "stats"),
    TENNIS("saveTennisStatsBulk", "stats"),
    VOLLEYBALL("saveVolleyballStatsBulk", "stats"),
    BASEBALL_BATTING("saveBaseballBattingStatsBulk", "battingStats"),
    BASEBALL_PITCHING("saveBaseballPitchingStatsBulk", "pitchingStats"),
    BASEBALL_FIELDING("saveBaseballFieldingStatsBulk", "fieldingStats"),
    FOOTBALL_OFFENSIVE("saveFootballOffensiveStatsBulk", "offensiveStats"),
    FOOTBALL_DEFENSIVE("saveFootballDefensiveStatsBulk", "defensiveStats"),
    FOOTBALL_SPECIAL_TEAMS("saveFootballSpecialTeamsStatsBulk", "specialTeamsStats");

    private final String field;
    private final String rows;

    StatsMutation(String field, String rows) {
        this.field = field;
        this.rows = rows;
    }

    String field() {
        return field;
    }

    String singlePlayerField() {
        return field.substring(0, field.length() - "Bulk".length());
    }

    String queryField() {
        return StringUtils.uncapitalize(singlePlayerField().substring("save".length()));
    }

    String rows() {
        return rows;
    }

    String responseType() {
        return Character.toUpperCase(field.charAt(0)) + field.substring(1) + "Response";
    }
}
