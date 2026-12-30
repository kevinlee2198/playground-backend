package com.wilton.playground.configuration;

import com.wilton.playground.common.api.geo.converter.PlaceDetailsToPlaceGraphQLDto;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.core.controller.converter.CreateGameInputGraphQLDtoToCreateGameRequest;
import com.wilton.playground.core.controller.converter.GameFilterInputGraphQLDtoToQueryGameRequest;
import com.wilton.playground.core.controller.converter.GameInvitationToGameInvitationGraphQLDto;
import com.wilton.playground.core.controller.converter.GameMediaToGameMediaGraphQLDto;
import com.wilton.playground.core.controller.converter.GameToGameGraphQLDto;
import com.wilton.playground.core.controller.converter.LogGameInputGraphQLDtoToLogGameRequest;
import com.wilton.playground.core.controller.converter.OwnedGuestToGuestGraphQLDto;
import com.wilton.playground.core.controller.converter.SaveGameScoreInputGraphQLDtoToSaveGameScoreRequest;
import com.wilton.playground.core.controller.converter.UpdateGameInputGraphQLDtoToUpdateGameRequest;
import com.wilton.playground.core.controller.converter.sport.baseball.BaseballGameMetadataToBaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.basketball.BasketballGameMetadataToBasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.football.FootballGameMetadataToFootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.pickleball.PickleballGameMetadataToPickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.soccer.SoccerGameMetadataToSoccerGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.tennis.TennisGameMetadataToTennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.volleyball.VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest;
import com.wilton.playground.league.casual.controller.converter.CreateGroupInputGraphQLDtoToCreateGroupRequest;
import com.wilton.playground.league.casual.controller.converter.CreateGroupPlaceholderPlayerInputGraphQLDtoToCreateRequest;
import com.wilton.playground.league.casual.controller.converter.GameSeriesToGameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.GroupMembershipToGroupMembershipGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.GroupPlayerToGroupPlayerGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.GroupToGroupGraphQLDto;
import com.wilton.playground.league.casual.controller.converter.UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest;
import com.wilton.playground.league.casual.controller.converter.UpdateGroupInputGraphQLDtoToUpdateGroupRequest;
import com.wilton.playground.league.casual.controller.converter.UpdateGroupPlaceholderPlayerInputGraphQLDtoToUpdateRequest;
import com.wilton.playground.league.competition.controller.converter.CopyTeamsFromPreviousSeasonInputGraphQLDtoToCopyTeamsRequest;
import com.wilton.playground.league.competition.controller.converter.CreateLeagueInputGraphQLDtoToCreateLeagueRequest;
import com.wilton.playground.league.competition.controller.converter.CreateLeaguePlaceholderPlayerInputGraphQLDtoToCreateRequest;
import com.wilton.playground.league.competition.controller.converter.CreateLeagueTeamInputGraphQLDtoToCreateLeagueTeamRequest;
import com.wilton.playground.league.competition.controller.converter.CreateOrganizationInputGraphQLDtoToCreateOrganizationRequest;
import com.wilton.playground.league.competition.controller.converter.CreateScheduledGameInputGraphQLDtoToCreateScheduledGameRequest;
import com.wilton.playground.league.competition.controller.converter.CreateSeasonInputGraphQLDtoToCreateSeasonRequest;
import com.wilton.playground.league.competition.controller.converter.GameResultToGameResultGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.LeagueMembershipToLeagueMembershipGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.LeaguePlayerToLeaguePlayerGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.LeagueTeamRosterToLeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.LeagueTeamToLeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.LeagueToLeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.OrganizationAdminToOrganizationAdminGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.OrganizationToOrganizationGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.SeasonToSeasonGraphQLDto;
import com.wilton.playground.league.competition.controller.converter.UpdateLeagueInputGraphQLDtoToUpdateLeagueRequest;
import com.wilton.playground.league.competition.controller.converter.UpdateLeaguePlaceholderPlayerInputGraphQLDtoToUpdateRequest;
import com.wilton.playground.league.competition.controller.converter.UpdateLeagueTeamInputGraphQLDtoToUpdateLeagueTeamRequest;
import com.wilton.playground.league.competition.controller.converter.UpdateOrganizationInputGraphQLDtoToUpdateOrganizationRequest;
import com.wilton.playground.league.competition.controller.converter.UpdateSeasonInputGraphQLDtoToUpdateSeasonRequest;
import com.wilton.playground.league.shared.controller.converter.CreateInviteLinkInputGraphQLDtoToCreateInviteLinkRequest;
import com.wilton.playground.league.shared.controller.converter.InvitationToInvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.converter.InviteLinkToInviteLinkGraphQLDto;
import com.wilton.playground.league.shared.controller.converter.InvitePreviewToInvitePreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.converter.ReportGameIssueInputGraphQLDtoToReportGameIssueRequest;
import com.wilton.playground.league.shared.controller.converter.SendInvitationsInputGraphQLDtoToSendInvitationsRequest;
import com.wilton.playground.notification.controller.converter.ChatMessageToChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.converter.ChatRoomMemberToChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.converter.ChatRoomToChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.converter.CreateDirectMessageInputGraphQLDtoToCreateDirectMessageRequest;
import com.wilton.playground.notification.controller.converter.CreateGroupChatInputGraphQLDtoToCreateGroupChatRequest;
import com.wilton.playground.notification.controller.converter.NotificationToNotificationGraphQLDto;
import com.wilton.playground.notification.controller.converter.SendChatMessageInputGraphQLDtoToSendChatMessageRequest;
import com.wilton.playground.notification.controller.converter.UpdateChatMessageInputGraphQLDtoToUpdateChatMessageRequest;
import com.wilton.playground.resource.controller.converter.ResourceMetadataToResourceGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BaseballBattingStatsToBaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BasketballStatsToBasketballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.PickleballStatsToPickleballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.SaveStatsInputGraphQLDtoToStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SoccerStatsToSoccerStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.TennisStatsToTennisStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.VolleyballStatsToVolleyballStatsGraphQLDto;
import com.wilton.playground.user.controller.converter.FollowRequestToFollowRequestGraphQLDto;
import com.wilton.playground.user.controller.converter.FollowToFollowGraphQLDto;
import com.wilton.playground.user.controller.converter.PlaygroundUserToUserGraphQLDto;
import com.wilton.playground.user.controller.converter.UpdateAthleticProfileInputGraphQLDtoToUpdateAthleticProfileRequest;
import com.wilton.playground.user.controller.converter.UpdateUserInputGraphQLDtoToUpdateUserRequest;
import com.wilton.playground.user.controller.converter.UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequest;
import com.wilton.playground.user.controller.converter.UserPreferencesToUserPreferencesGraphQLDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.FormatterRegistry;
import org.springframework.util.CollectionUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
class WebConfiguration implements WebMvcConfigurer {
    private final PlaygroundConfigurationProperties configurationProperties;

    @Autowired
    WebConfiguration(PlaygroundConfigurationProperties configurationProperties) {
        this.configurationProperties = configurationProperties;
    }

    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(new BaseballBattingStatsToBaseballBattingStatsGraphQLDto());
        registry.addConverter(new BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto());
        registry.addConverter(new BaseballGameMetadataToBaseballGameMetadataGraphQLDto());
        registry.addConverter(new BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto());
        registry.addConverter(new BasketballStatsToBasketballStatsGraphQLDto());
        registry.addConverter(new BasketballGameMetadataToBasketballGameMetadataGraphQLDto());
        registry.addConverter(new ChatMessageToChatMessageGraphQLDto());
        registry.addConverter(new ChatRoomMemberToChatRoomMemberGraphQLDto());
        registry.addConverter(new ChatRoomToChatRoomGraphQLDto());
        registry.addConverter(new CreateDirectMessageInputGraphQLDtoToCreateDirectMessageRequest());
        registry.addConverter(new CreateGameInputGraphQLDtoToCreateGameRequest());
        registry.addConverter(new CreateGroupChatInputGraphQLDtoToCreateGroupChatRequest());
        registry.addConverter(new CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest());
        registry.addConverter(new GameSeriesToGameSeriesGraphQLDto());
        registry.addConverter(new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest());
        registry.addConverter(new CreateGroupInputGraphQLDtoToCreateGroupRequest());
        registry.addConverter(new CreateGroupPlaceholderPlayerInputGraphQLDtoToCreateRequest());
        registry.addConverter(new GroupMembershipToGroupMembershipGraphQLDto());
        registry.addConverter(new GroupPlayerToGroupPlayerGraphQLDto());
        registry.addConverter(new GroupToGroupGraphQLDto());
        registry.addConverter(new UpdateGroupInputGraphQLDtoToUpdateGroupRequest());
        registry.addConverter(new UpdateGroupPlaceholderPlayerInputGraphQLDtoToUpdateRequest());
        registry.addConverter(new CreateInviteLinkInputGraphQLDtoToCreateInviteLinkRequest());
        registry.addConverter(new CopyTeamsFromPreviousSeasonInputGraphQLDtoToCopyTeamsRequest());
        registry.addConverter(new CreateLeagueInputGraphQLDtoToCreateLeagueRequest());
        registry.addConverter(new CreateLeaguePlaceholderPlayerInputGraphQLDtoToCreateRequest());
        registry.addConverter(new CreateLeagueTeamInputGraphQLDtoToCreateLeagueTeamRequest());
        registry.addConverter(new CreateScheduledGameInputGraphQLDtoToCreateScheduledGameRequest());
        registry.addConverter(new GameResultToGameResultGraphQLDto());
        registry.addConverter(new CreateOrganizationInputGraphQLDtoToCreateOrganizationRequest());
        registry.addConverter(new CreateSeasonInputGraphQLDtoToCreateSeasonRequest());
        registry.addConverter(new SeasonToSeasonGraphQLDto());
        registry.addConverter(new UpdateSeasonInputGraphQLDtoToUpdateSeasonRequest());
        registry.addConverter(new LeagueMembershipToLeagueMembershipGraphQLDto());
        registry.addConverter(new LeaguePlayerToLeaguePlayerGraphQLDto());
        registry.addConverter(new LeagueTeamRosterToLeagueTeamRosterGraphQLDto());
        registry.addConverter(new LeagueTeamToLeagueTeamGraphQLDto());
        registry.addConverter(new LeagueToLeagueGraphQLDto());
        registry.addConverter(new OrganizationAdminToOrganizationAdminGraphQLDto());
        registry.addConverter(new OrganizationToOrganizationGraphQLDto());
        registry.addConverter(new UpdateLeagueInputGraphQLDtoToUpdateLeagueRequest());
        registry.addConverter(new UpdateLeaguePlaceholderPlayerInputGraphQLDtoToUpdateRequest());
        registry.addConverter(new UpdateLeagueTeamInputGraphQLDtoToUpdateLeagueTeamRequest());
        registry.addConverter(new UpdateOrganizationInputGraphQLDtoToUpdateOrganizationRequest());
        registry.addConverter(new FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto());
        registry.addConverter(new FootballGameMetadataToFootballGameMetadataGraphQLDto());
        registry.addConverter(new FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto());
        registry.addConverter(new FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto());
        registry.addConverter(new FollowRequestToFollowRequestGraphQLDto());
        registry.addConverter(new FollowToFollowGraphQLDto());
        registry.addConverter(new GameFilterInputGraphQLDtoToQueryGameRequest());
        registry.addConverter(new GameInvitationToGameInvitationGraphQLDto());
        registry.addConverter(new GameMediaToGameMediaGraphQLDto());
        registry.addConverter(new GameToGameGraphQLDto());
        registry.addConverter(new OwnedGuestToGuestGraphQLDto());
        registry.addConverter(new InvitationToInvitationGraphQLDto());
        registry.addConverter(new InviteLinkToInviteLinkGraphQLDto());
        registry.addConverter(new InvitePreviewToInvitePreviewGraphQLDto());
        registry.addConverter(new LogGameInputGraphQLDtoToLogGameRequest());
        registry.addConverter(new NotificationToNotificationGraphQLDto());
        registry.addConverter(new PickleballGameMetadataToPickleballGameMetadataGraphQLDto());
        registry.addConverter(new PickleballStatsToPickleballStatsGraphQLDto());
        registry.addConverter(new PlaceDetailsToPlaceGraphQLDto());
        registry.addConverter(new PlaygroundUserToUserGraphQLDto());
        registry.addConverter(new ResourceMetadataToResourceGraphQLDto());
        registry.addConverter(new SaveGameScoreInputGraphQLDtoToSaveGameScoreRequest());
        registry.addConverter(new SaveStatsInputGraphQLDtoToStatsSaveRequest());
        registry.addConverter(new SendChatMessageInputGraphQLDtoToSendChatMessageRequest());
        registry.addConverter(new SendInvitationsInputGraphQLDtoToSendInvitationsRequest());
        registry.addConverter(new ReportGameIssueInputGraphQLDtoToReportGameIssueRequest());
        registry.addConverter(new SoccerGameMetadataToSoccerGameMetadataGraphQLDto());
        registry.addConverter(new SoccerStatsToSoccerStatsGraphQLDto());
        registry.addConverter(new TennisGameMetadataToTennisGameMetadataGraphQLDto());
        registry.addConverter(new TennisStatsToTennisStatsGraphQLDto());
        registry.addConverter(new UpdateChatMessageInputGraphQLDtoToUpdateChatMessageRequest());
        registry.addConverter(new UpdateGameInputGraphQLDtoToUpdateGameRequest());
        registry.addConverter(new UpdateAthleticProfileInputGraphQLDtoToUpdateAthleticProfileRequest());
        registry.addConverter(new UpdateUserInputGraphQLDtoToUpdateUserRequest());
        registry.addConverter(new UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequest());
        registry.addConverter(new UserPreferencesToUserPreferencesGraphQLDto());
        registry.addConverter(new VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto());
        registry.addConverter(new VolleyballStatsToVolleyballStatsGraphQLDto());
    }

    @Bean
    public CorsFilter corsFilter() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        CorsConfiguration config = configurationProperties.getCors();
        if (!CollectionUtils.isEmpty(config.getAllowedOrigins())
                || !CollectionUtils.isEmpty(config.getAllowedOriginPatterns())) {
            source.registerCorsConfiguration("/api/**", config);
            source.registerCorsConfiguration("/graphql/**", config);
        }
        return new CorsFilter(source);
    }
}
