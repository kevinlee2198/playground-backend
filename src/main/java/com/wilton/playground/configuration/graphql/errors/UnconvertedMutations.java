package com.wilton.playground.configuration.graphql.errors;

import java.util.Set;

final class UnconvertedMutations {

    static final Set<String> NAMES = Set.of(
            "addGameSeriesSkipDate",
            "confirmGameResult",
            "createGameSeries",
            "createScheduledGame",
            "createScheduledGames",
            "disputeGameResult",
            "endGameSeries",
            "forfeitGame",
            "refreshSideFromTeam",
            "removeGameSeriesSkipDate",
            "reportGameIssue",
            "updateGameSeries",
            "voidGameResult");

    private UnconvertedMutations() {}
}
