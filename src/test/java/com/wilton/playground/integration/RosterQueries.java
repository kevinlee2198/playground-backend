package com.wilton.playground.integration;

final class RosterQueries {

    static final String TEAM_NAMES = "sides { id name }";
    static final String ATHLETES = athletes("id");

    private RosterQueries() {}

    static String athletes(String userSelection) {
        return "sides { id name athletes { id person { name user { %s } } } }".formatted(userSelection);
    }

    static String ofGame(String gameId, String selection) {
        return "query { game(id: %s) { id %s } }".formatted(gameId, selection);
    }
}
