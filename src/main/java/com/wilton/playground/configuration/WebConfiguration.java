package com.wilton.playground.configuration;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.api.geo.converter.LocationToLocationGraphQLDto;
import com.wilton.playground.common.file.controller.converter.ResourceMetadataToResourceGraphQLDto;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.core.controller.converter.AddIndividualParticipantInputGraphQLDtoToCreateIndividualParticipantRequest;
import com.wilton.playground.core.controller.converter.AddTeamInstanceDataGraphQLDtoToCreateTeamInstanceRequest;
import com.wilton.playground.core.controller.converter.AddTeamInstanceInputGraphQLDtoToCreateTeamInstanceRequest;
import com.wilton.playground.core.controller.converter.CreateGameInputGraphQLDtoToCreateGameRequest;
import com.wilton.playground.core.controller.converter.GameFilterInputGraphQLDtoToQueryGameRequest;
import com.wilton.playground.core.controller.converter.GameInvitationToGameInvitationGraphQLDto;
import com.wilton.playground.core.controller.converter.GameMediaToGameMediaGraphQLDto;
import com.wilton.playground.core.controller.converter.GameSubscriptionEventToGameSubscriptionEventGraphQLDto;
import com.wilton.playground.core.controller.converter.GameToGameGraphQLDto;
import com.wilton.playground.core.controller.converter.IndividualParticipantToIndividualParticipantGraphQLDto;
import com.wilton.playground.core.controller.converter.PlayerToPlayerGraphQLDto;
import com.wilton.playground.core.controller.converter.StartLivestreamInputGraphQLDtoToStartLivestreamRequest;
import com.wilton.playground.core.controller.converter.TeamInstanceToTeamGraphQLDto;
import com.wilton.playground.core.controller.converter.UpdateGameInputGraphQLDtoToUpdateGameRequest;
import com.wilton.playground.core.controller.converter.UpdateIndividualParticipantInputGraphQLDtoToUpdateIndividualParticipantRequest;
import com.wilton.playground.core.controller.converter.UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest;
import com.wilton.playground.core.controller.converter.UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest;
import com.wilton.playground.core.controller.converter.UpdateTeamInstanceInputGraphQLDtoToUpdateTeamInstanceSaveRequest;
import com.wilton.playground.core.controller.converter.sport.baseball.BaseballGameMetadataToBaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.baseball.BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.basketball.BasketballGameMetadataToBasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.basketball.BasketballIndividualMetadataToBasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.basketball.BasketballTeamMetadataToBasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.football.FootballGameMetadataToFootballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.football.FootballTeamMetadataToFootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.pickleball.PickleballGameMetadataToPickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.pickleball.PickleballGameScoreToPickleballGameScoreGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.pickleball.PickleballIndividualMetadataToPickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.pickleball.PickleballTeamMetadataToPickleballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.tennis.TennisGameMetadataToTennisGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.tennis.TennisIndividualMetadataToTennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.tennis.TennisSetScoreToTennisSetScoreGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.tennis.TennisTeamMetadataToTennisParticipantMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.volleyball.VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.volleyball.VolleyballSetScoreToVolleyballSetScoreGraphQLDto;
import com.wilton.playground.core.controller.converter.sport.volleyball.VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto;
import com.wilton.playground.notification.controller.converter.AbstractChatEventToChatEventGraphQLDto;
import com.wilton.playground.notification.controller.converter.ChatMessageToChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.converter.ChatRoomMemberToChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.converter.ChatRoomToChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.converter.CreateDirectMessageInputGraphQLDtoToCreateDirectMessageRequest;
import com.wilton.playground.notification.controller.converter.CreateGroupChatInputGraphQLDtoToCreateGroupChatRequest;
import com.wilton.playground.notification.controller.converter.NotificationEventToNotificationEventGraphQLDto;
import com.wilton.playground.notification.controller.converter.NotificationToNotificationGraphQLDto;
import com.wilton.playground.notification.controller.converter.SendChatMessageInputGraphQLDtoToSendChatMessageRequest;
import com.wilton.playground.notification.controller.converter.UpdateChatMessageInputGraphQLDtoToUpdateChatMessageRequest;
import com.wilton.playground.statistic.controller.converter.BaseballBattingStatsToBaseballBattingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BasketballBoxScoreToBasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.controller.converter.FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.PickleballStatisticsToPickleballStatisticsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBaseballPitchingStatsInputGraphQLDtoToBaseballPitchingStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBasketballBoxScoreDataGraphQLDtoToBasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveBasketballBoxScoreInputGraphQLDtoToBasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveFootballDefensiveStatsDataGraphQLDtoToFootballDefensiveStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveFootballDefensiveStatsInputGraphQLDtoToFootballDefensiveStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveFootballOffensiveStatsDataGraphQLDtoToFootballOffensiveStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveFootballOffensiveStatsInputGraphQLDtoToFootballOffensiveStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveFootballSpecialTeamsStatsDataGraphQLDtoToFootballSpecialTeamsStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveFootballSpecialTeamsStatsInputGraphQLDtoToFootballSpecialTeamsStatsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SavePickleballStatisticsDataGraphQLDtoToPickleballStatisticsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SavePickleballStatisticsInputGraphQLDtoToPickleballStatisticsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveTennisStatisticsDataGraphQLDtoToTennisStatisticsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveTennisStatisticsInputGraphQLDtoToTennisStatisticsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest;
import com.wilton.playground.statistic.controller.converter.SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest;
import com.wilton.playground.statistic.controller.converter.TennisStatisticsToTennisStatisticsGraphQLDto;
import com.wilton.playground.statistic.controller.converter.VolleyballStatisticsToVolleyballStatisticsGraphQLDto;
import com.wilton.playground.user.controller.converter.FollowRequestToFollowRequestGraphQLDto;
import com.wilton.playground.user.controller.converter.FollowToFollowGraphQLDto;
import com.wilton.playground.user.controller.converter.PlaygroundUserToUserGraphQLDto;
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
public class WebConfiguration implements WebMvcConfigurer {
    private final PlaygroundConfigurationProperties configurationProperties;

    @Autowired
    public WebConfiguration(PlaygroundConfigurationProperties configurationProperties) {
        this.configurationProperties = configurationProperties;
    }

    @Override
    // see https://docs.spring.io/spring-framework/docs/current/reference/html/web.html#mvc-config-conversion
    public void addFormatters(FormatterRegistry registry) {
        WebMvcConfigurer.super.addFormatters(registry);

        // converters are used to convert between contract obj/dtos of different modules
        // alphabetical order
        registry.addConverter(new AbstractChatEventToChatEventGraphQLDto());
        registry.addConverter(new AddIndividualParticipantInputGraphQLDtoToCreateIndividualParticipantRequest());
        registry.addConverter(new AddTeamInstanceDataGraphQLDtoToCreateTeamInstanceRequest());
        registry.addConverter(new AddTeamInstanceInputGraphQLDtoToCreateTeamInstanceRequest());
        registry.addConverter(new BaseballBattingStatsToBaseballBattingStatsGraphQLDto());
        registry.addConverter(new BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto());
        registry.addConverter(new BaseballGameMetadataToBaseballGameMetadataGraphQLDto());
        registry.addConverter(new BaseballPitchingStatsToBaseballPitchingStatsGraphQLDto());
        registry.addConverter(new BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto());
        registry.addConverter(new BasketballBoxScoreToBasketballBoxScoreGraphQLDto());
        registry.addConverter(new BasketballGameMetadataToBasketballGameMetadataGraphQLDto());
        registry.addConverter(new BasketballIndividualMetadataToBasketballParticipantMetadataGraphQLDto());
        registry.addConverter(new BasketballTeamMetadataToBasketballParticipantMetadataGraphQLDto());
        registry.addConverter(new ChatMessageToChatMessageGraphQLDto());
        registry.addConverter(new ChatRoomMemberToChatRoomMemberGraphQLDto());
        registry.addConverter(new ChatRoomToChatRoomGraphQLDto());
        registry.addConverter(new CreateDirectMessageInputGraphQLDtoToCreateDirectMessageRequest());
        registry.addConverter(new CreateGameInputGraphQLDtoToCreateGameRequest());
        registry.addConverter(new CreateGroupChatInputGraphQLDtoToCreateGroupChatRequest());
        registry.addConverter(new FootballDefensiveStatsToFootballDefensiveStatsGraphQLDto());
        registry.addConverter(new FootballGameMetadataToFootballGameMetadataGraphQLDto());
        registry.addConverter(new FootballOffensiveStatsToFootballOffensiveStatsGraphQLDto());
        registry.addConverter(new FootballSpecialTeamsStatsToFootballSpecialTeamsStatsGraphQLDto());
        registry.addConverter(new FootballTeamMetadataToFootballParticipantMetadataGraphQLDto());
        registry.addConverter(new FollowRequestToFollowRequestGraphQLDto());
        registry.addConverter(new FollowToFollowGraphQLDto());
        registry.addConverter(new GameFilterInputGraphQLDtoToQueryGameRequest());
        registry.addConverter(new GameInvitationToGameInvitationGraphQLDto());
        registry.addConverter(new GameMediaToGameMediaGraphQLDto());
        registry.addConverter(new GameSubscriptionEventToGameSubscriptionEventGraphQLDto());
        registry.addConverter(new GameToGameGraphQLDto());
        registry.addConverter(new IndividualParticipantToIndividualParticipantGraphQLDto());
        registry.addConverter(new LocationInputGraphQlDtoToLocation());
        registry.addConverter(new LocationToLocationGraphQLDto());
        registry.addConverter(new NotificationEventToNotificationEventGraphQLDto());
        registry.addConverter(new NotificationToNotificationGraphQLDto());
        registry.addConverter(new PickleballGameMetadataToPickleballGameMetadataGraphQLDto());
        registry.addConverter(new PickleballGameScoreToPickleballGameScoreGraphQLDto());
        registry.addConverter(new PickleballIndividualMetadataToPickleballParticipantMetadataGraphQLDto());
        registry.addConverter(new PickleballStatisticsToPickleballStatisticsGraphQLDto());
        registry.addConverter(new PickleballTeamMetadataToPickleballParticipantMetadataGraphQLDto());
        registry.addConverter(new PlayerToPlayerGraphQLDto());
        registry.addConverter(new PlaygroundUserToUserGraphQLDto());
        registry.addConverter(new ResourceMetadataToResourceGraphQLDto());
        registry.addConverter(new SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest());
        registry.addConverter(new SaveBaseballBattingStatsInputGraphQLDtoToBaseballBattingStatsSaveRequest());
        registry.addConverter(new SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequest());
        registry.addConverter(new SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequest());
        registry.addConverter(new SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequest());
        registry.addConverter(new SaveBaseballPitchingStatsInputGraphQLDtoToBaseballPitchingStatsSaveRequest());
        registry.addConverter(new SaveBasketballBoxScoreDataGraphQLDtoToBasketballBoxScoreSaveRequest());
        registry.addConverter(new SaveBasketballBoxScoreInputGraphQLDtoToBasketballBoxScoreSaveRequest());
        registry.addConverter(new SaveFootballDefensiveStatsDataGraphQLDtoToFootballDefensiveStatsSaveRequest());
        registry.addConverter(new SaveFootballDefensiveStatsInputGraphQLDtoToFootballDefensiveStatsSaveRequest());
        registry.addConverter(new SaveFootballOffensiveStatsDataGraphQLDtoToFootballOffensiveStatsSaveRequest());
        registry.addConverter(new SaveFootballOffensiveStatsInputGraphQLDtoToFootballOffensiveStatsSaveRequest());
        registry.addConverter(new SaveFootballSpecialTeamsStatsDataGraphQLDtoToFootballSpecialTeamsStatsSaveRequest());
        registry.addConverter(new SaveFootballSpecialTeamsStatsInputGraphQLDtoToFootballSpecialTeamsStatsSaveRequest());
        registry.addConverter(new SavePickleballStatisticsDataGraphQLDtoToPickleballStatisticsSaveRequest());
        registry.addConverter(new SavePickleballStatisticsInputGraphQLDtoToPickleballStatisticsSaveRequest());
        registry.addConverter(new SaveTennisStatisticsDataGraphQLDtoToTennisStatisticsSaveRequest());
        registry.addConverter(new SaveTennisStatisticsInputGraphQLDtoToTennisStatisticsSaveRequest());
        registry.addConverter(new SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest());
        registry.addConverter(new SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest());
        registry.addConverter(new SendChatMessageInputGraphQLDtoToSendChatMessageRequest());
        registry.addConverter(new StartLivestreamInputGraphQLDtoToStartLivestreamRequest());
        registry.addConverter(new TeamInstanceToTeamGraphQLDto());
        registry.addConverter(new TennisGameMetadataToTennisGameMetadataGraphQLDto());
        registry.addConverter(new TennisIndividualMetadataToTennisParticipantMetadataGraphQLDto());
        registry.addConverter(new TennisSetScoreToTennisSetScoreGraphQLDto());
        registry.addConverter(new TennisStatisticsToTennisStatisticsGraphQLDto());
        registry.addConverter(new TennisTeamMetadataToTennisParticipantMetadataGraphQLDto());
        registry.addConverter(new UpdateChatMessageInputGraphQLDtoToUpdateChatMessageRequest());
        registry.addConverter(new UpdateGameInputGraphQLDtoToUpdateGameRequest());
        registry.addConverter(new UpdateIndividualParticipantInputGraphQLDtoToUpdateIndividualParticipantRequest());
        registry.addConverter(new UpdateLivestreamInputGraphQLDtoToUpdateLivestreamRequest());
        registry.addConverter(new UpdatePlayerInputGraphQLDtoToUpdatePlayerRequest());
        registry.addConverter(new UpdateTeamInstanceInputGraphQLDtoToUpdateTeamInstanceSaveRequest());
        registry.addConverter(new UpdateUserInputGraphQLDtoToUpdateUserRequest());
        registry.addConverter(new UpdateUserPreferencesInputGraphQLDtoToUpdateUserPreferencesRequest());
        registry.addConverter(new UserPreferencesToUserPreferencesGraphQLDto());
        registry.addConverter(new VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto());
        registry.addConverter(new VolleyballSetScoreToVolleyballSetScoreGraphQLDto());
        registry.addConverter(new VolleyballStatisticsToVolleyballStatisticsGraphQLDto());
        registry.addConverter(new VolleyballTeamMetadataToVolleyballParticipantMetadataGraphQLDto());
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
