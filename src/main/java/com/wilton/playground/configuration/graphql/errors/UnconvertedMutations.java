package com.wilton.playground.configuration.graphql.errors;

import java.util.Set;

final class UnconvertedMutations {

    static final Set<String> NAMES = Set.of(
            "acceptInvitation",
            "addGameSeriesSkipDate",
            "addLeaguePlayerToTeam",
            "addOrganizationAdmin",
            "confirmGameResult",
            "copyTeamsFromPreviousSeason",
            "createGameFromSeriesOccurrence",
            "createGameSeries",
            "createInviteLink",
            "createLeagueTeam",
            "createScheduledGame",
            "createScheduledGames",
            "declineInvitation",
            "deleteLeagueTeam",
            "disputeGameResult",
            "endGameSeries",
            "forfeitGame",
            "redeemInviteLink",
            "refreshSideFromTeam",
            "removeGameSeriesSkipDate",
            "removeLeaguePlayerFromTeam",
            "removeOrganizationAdmin",
            "reportGameIssue",
            "resendInvitation",
            "revokeInvitation",
            "revokeInviteLink",
            "sendInvitations",
            "setLeagueTeamCaptain",
            "swapLeagueTeamPlayer",
            "updateGameSeries",
            "updateLeagueTeam",
            "voidGameResult");

    private UnconvertedMutations() {}
}
