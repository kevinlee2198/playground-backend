package com.wilton.playground.configuration.graphql.errors;

import java.util.Set;

final class UnconvertedMutations {

    static final Set<String> NAMES = Set.of(
            "addGameSeriesSkipDate",
            "createGameSeries",
            "createScheduledGame",
            "createScheduledGames",
            "endGameSeries",
            "refreshSideFromTeam",
            "removeGameSeriesSkipDate",
            "reportGameIssue",
            "updateGameSeries");

    private UnconvertedMutations() {}
}
