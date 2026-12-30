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
            "createGroupPlaceholderPlayer",
            "createInviteLink",
            "createLeaguePlaceholderPlayer",
            "createLeagueTeam",
            "createScheduledGame",
            "createScheduledGames",
            "declineInvitation",
            "deleteGroupPlaceholderPlayer",
            "deleteLeaguePlaceholderPlayer",
            "deleteLeagueTeam",
            "disputeGameResult",
            "endGameSeries",
            "forfeitGame",
            "redeemInviteLink",
            "refreshSideFromTeam",
            "removeGameSeriesSkipDate",
            "removeGroupPlayer",
            "removeLeaguePlayer",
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
            "updateGroupPlaceholderPlayer",
            "updateLeaguePlaceholderPlayer",
            "updateLeagueTeam",
            "voidGameResult");

    private UnconvertedMutations() {}
}
