package com.wilton.playground.configuration.graphql;

import graphql.TypeResolutionEnvironment;
import graphql.schema.GraphQLObjectType;
import graphql.schema.TypeResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.graphql.execution.RuntimeWiringConfigurer;

@Configuration
public class ResultUnionTypeResolverConfiguration {

    @Bean
    public RuntimeWiringConfigurer resultUnionTypeResolverConfigurer() {
        TypeResolver resolver = this::resolveType;
        return wiringBuilder -> {
            // Game unions
            wiringBuilder.type("CreateGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("StartGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("EndGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("FinalizeGameResultsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UnfinalizeGameResultsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddGameParticipantResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddGameParticipantsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateGameParticipantResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateGameParticipantsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGameParticipantResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGameParticipantsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddUserToTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddUsersToTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddGuestToTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveUserFromTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveUsersFromTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("IndividualParticipantWho", b -> b.typeResolver(resolver));
            // Game editor/ownership unions
            wiringBuilder.type("AddGameEditorResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGameEditorResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("TransferGameOwnershipResult", b -> b.typeResolver(resolver));
            // Game media unions
            wiringBuilder.type("ResolveUrlResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddGameMediaLinkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteGameMediaResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("StartLivestreamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("EndLivestreamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateLivestreamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("LivestreamHeartbeatResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ConfirmGameMediaUploadResult", b -> b.typeResolver(resolver));
            // User unions
            wiringBuilder.type("UpdateUserResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateUserPreferencesResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateAthleticProfileResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RotateIcalTokenResult", b -> b.typeResolver(resolver));
            // Follow unions
            wiringBuilder.type("FollowUserResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UnfollowUserResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveFollowerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("BlockUserResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UnblockUserResult", b -> b.typeResolver(resolver));
            // Follow request unions
            wiringBuilder.type("ApproveFollowRequestResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeclineFollowRequestResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CancelFollowRequestResult", b -> b.typeResolver(resolver));
            // Chat unions
            wiringBuilder.type("CreateDirectMessageResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateGroupChatResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddChatRoomMemberResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveChatRoomMemberResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RenameChatRoomResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateChatRoomMemberRoleResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("LeaveChatRoomResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SendChatMessageResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateChatMessageResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteChatMessageResult", b -> b.typeResolver(resolver));
            // Notification unions
            wiringBuilder.type("ReadNotificationsResult", b -> b.typeResolver(resolver));
            // Statistic unions
            wiringBuilder.type("SaveBasketballStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBasketballStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballOffensiveStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballOffensiveStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballDefensiveStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballDefensiveStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballSpecialTeamsStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballSpecialTeamsStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SavePickleballStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SavePickleballStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveTennisStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveTennisStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballBattingStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballBattingStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballPitchingStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballPitchingStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballFieldingStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballFieldingStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveVolleyballStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveVolleyballStatsBulkResult", b -> b.typeResolver(resolver));
            // Game invitation unions
            wiringBuilder.type("SendGameInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SendGameInvitationsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AcceptGameInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeclineGameInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CancelGameInvitationResult", b -> b.typeResolver(resolver));
            // Resource unions
            wiringBuilder.type("RequestUploadResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ConfirmUploadResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteResourceResult", b -> b.typeResolver(resolver));
            // Organization / League / Season unions
            wiringBuilder.type("CreateOrganizationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateOrganizationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ArchiveOrganizationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddOrganizationAdminResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveOrganizationAdminResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("LeaveOrganizationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateLeagueResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateLeagueResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ArchiveLeagueResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddLeagueMemberResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("PromoteToLeagueAdminResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DemoteFromLeagueAdminResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveLeagueMemberResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("LeaveLeagueResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateSeasonResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateSeasonResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SetSeasonStatusResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteSeasonResult", b -> b.typeResolver(resolver));
            // LeagueTeam / LeaguePlayer unions
            wiringBuilder.type("CreateLeagueTeamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateLeagueTeamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SetLeagueTeamCaptainResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteLeagueTeamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CopyTeamsFromPreviousSeasonResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateLeaguePlaceholderPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateLeaguePlaceholderPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteLeaguePlaceholderPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddLeaguePlayerToTeamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveLeaguePlayerFromTeamResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SwapLeagueTeamPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveLeaguePlayerResult", b -> b.typeResolver(resolver));
            // League schedule unions
            wiringBuilder.type("CreateScheduledGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateScheduledGamesBatchResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RescheduleGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CancelGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ForfeitGameResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RefreshTeamInstanceResult", b -> b.typeResolver(resolver));
            // League game-result unions
            wiringBuilder.type("ReportGameResultResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ReportGameResultWithScoreResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ConfirmGameResultResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DisputeGameResultResult", b -> b.typeResolver(resolver));
            // League game-issue unions (PR 11)
            wiringBuilder.type("ReportGameIssueResult", b -> b.typeResolver(resolver));
            // Group unions (casual track)
            wiringBuilder.type("CreateGroupResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateGroupResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ArchiveGroupResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddGroupMemberResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("PromoteToGroupAdminResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DemoteFromGroupAdminResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGroupMemberResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("LeaveGroupResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateGroupPlaceholderPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateGroupPlaceholderPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeleteGroupPlaceholderPlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGroupPlayerResult", b -> b.typeResolver(resolver));
            // GameSeries unions (casual track, PR 9)
            wiringBuilder.type("CreateGameSeriesResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdateGameSeriesResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("EndGameSeriesResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddGameSeriesSkipDateResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGameSeriesSkipDateResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateGameFromSeriesOccurrenceResult", b -> b.typeResolver(resolver));
            // RSVP unions (casual track, PR 10)
            wiringBuilder.type("UpsertOccurrenceRsvpResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveOccurrenceRsvpResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("WithdrawFromOccurrenceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpsertStandingRsvpResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveStandingRsvpResult", b -> b.typeResolver(resolver));
            // League invitation / invite-link unions
            wiringBuilder.type("SendInvitationsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("ResendInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RevokeInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AcceptInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeclineInvitationResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("CreateInviteLinkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RevokeInviteLinkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RedeemInviteLinkResult", b -> b.typeResolver(resolver));
        };
    }

    private GraphQLObjectType resolveType(TypeResolutionEnvironment env) {
        Object obj = env.getObject();
        String className = obj.getClass().getSimpleName();
        // Error records match directly (e.g., GameNotFoundError -> GameNotFoundError)
        // Response DTOs need suffix stripped (e.g., CreateGameResponseGraphQLDto -> CreateGameResponse)
        String typeName = className.endsWith("GraphQLDto")
                ? className.substring(0, className.length() - "GraphQLDto".length())
                : className;
        return env.getSchema().getObjectType(typeName);
    }
}
