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
            wiringBuilder.type("AddPlayerToTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("AddPlayersToTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemovePlayerFromTeamInstanceResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemovePlayersFromTeamInstanceResult", b -> b.typeResolver(resolver));
            // Game editor/ownership unions
            wiringBuilder.type("AddGameEditorResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("RemoveGameEditorResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("TransferGameOwnershipResult", b -> b.typeResolver(resolver));
            // Player unions
            wiringBuilder.type("CreatePlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("UpdatePlayerResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("DeletePlayerResult", b -> b.typeResolver(resolver));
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
            wiringBuilder.type("SaveBasketballBoxScoreResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBasketballBoxScoresResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballOffensiveStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballOffensiveStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballDefensiveStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballDefensiveStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballSpecialTeamsStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveFootballSpecialTeamsStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SavePickleballStatisticsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SavePickleballStatisticsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveTennisStatisticsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveTennisStatisticsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballBattingStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballBattingStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballPitchingStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballPitchingStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballFieldingStatsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveBaseballFieldingStatsBulkResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveVolleyballStatisticsResult", b -> b.typeResolver(resolver));
            wiringBuilder.type("SaveVolleyballStatisticsBulkResult", b -> b.typeResolver(resolver));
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
