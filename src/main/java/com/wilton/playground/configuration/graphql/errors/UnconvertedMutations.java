package com.wilton.playground.configuration.graphql.errors;

import java.util.Set;

final class UnconvertedMutations {

    static final Set<String> NAMES = Set.of(
            "addGameSeriesSkipDate",
            "addLeaguePlayerToTeam",
            "confirmGameResult",
            "copyTeamsFromPreviousSeason",
            "createGameFromSeriesOccurrence",
            "createGameSeries",
            "createLeagueTeam",
            "createScheduledGame",
            "createScheduledGames",
            "deleteLeagueTeam",
            "disputeGameResult",
            "endGameSeries",
            "forfeitGame",
            "refreshSideFromTeam",
            "removeGameSeriesSkipDate",
            "removeLeaguePlayerFromTeam",
            "reportGameIssue",
            "setLeagueTeamCaptain",
            "swapLeagueTeamPlayer",
            "updateGameSeries",
            "updateLeagueTeam",
            "voidGameResult");

    private UnconvertedMutations() {}
}
