package com.wilton.playground.configuration;

import com.wilton.playground.api.game.converter.GameDtoRequestSaveToGameSaveRequest;
import com.wilton.playground.api.game.converter.LivestreamDtoRequestSaveToLivestreamSaveRequest;
import com.wilton.playground.api.game.converter.LivestreamToLivestreamDtoResponseFull;
import com.wilton.playground.api.game.converter.PlayerDtoRequestSaveToPlayerSaveRequest;
import com.wilton.playground.api.game.converter.PlayerToPlayerDtoResponseFull;
import com.wilton.playground.api.game.converter.TeamDtoRequestSaveToTeamSaveRequest;
import com.wilton.playground.api.game.converter.TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest;
import com.wilton.playground.api.game.converter.TeamInstanceToTeamInstanceDtoResponseFull;
import com.wilton.playground.api.game.converter.TeamScoreToGameDtoResponseTeamScore;
import com.wilton.playground.api.game.converter.TeamToTeamDtoResponseFull;
import com.wilton.playground.api.game.statistic.converter.BasketballBoxScoreDtoRequestSaveToBasketballBoxScoreSaveRequest;
import com.wilton.playground.api.game.statistic.converter.BasketballBoxScoreToBasketBoxScoreDtoResponseFull;
import com.wilton.playground.api.graphql.game.converter.GameToGameGraphQLDto;
import com.wilton.playground.api.graphql.game.converter.GameToSaveGameResponse;
import com.wilton.playground.api.graphql.game.converter.LivestreamToEndLivestreamResponse;
import com.wilton.playground.api.graphql.game.converter.LivestreamToLivestreamGraphQLDto;
import com.wilton.playground.api.graphql.game.converter.LivestreamToSaveLivestreamResponse;
import com.wilton.playground.api.graphql.game.converter.PlayerToPlayerGraphQLDto;
import com.wilton.playground.api.graphql.game.converter.PlayerToSavePlayerResponse;
import com.wilton.playground.api.graphql.game.converter.SaveGameInputToGameSaveRequest;
import com.wilton.playground.api.graphql.game.converter.SaveLivestreamInputToLivestreamSaveRequest;
import com.wilton.playground.api.graphql.game.converter.SavePlayerInputToPlayerSaveRequest;
import com.wilton.playground.api.graphql.game.converter.SaveTeamInstanceInputToTeamInstanceSaveRequest;
import com.wilton.playground.api.graphql.game.converter.TeamInstanceToSaveTeamInstanceResponse;
import com.wilton.playground.api.graphql.game.converter.TeamInstanceToTeamInstanceGraphQLDto;
import com.wilton.playground.api.graphql.statistic.converter.BasketballBoxScoreToSaveBasketballBoxScoreResponse;
import com.wilton.playground.api.graphql.statistic.converter.SaveBasketballBoxScoreInputToBasketballBoxScoreSaveRequest;
import com.wilton.playground.game.converter.GameSaveRequestToGame;
import com.wilton.playground.game.converter.PlayerSaveRequestToPlayer;
import com.wilton.playground.game.converter.TeamSaveRequestToTeam;
import com.wilton.playground.game.statistic.converter.BasketballBoxScoreSaveRequestToBasketballBoxScore;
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
        registry.addConverter(new BasketballBoxScoreDtoRequestSaveToBasketballBoxScoreSaveRequest());
        registry.addConverter(new BasketballBoxScoreToBasketBoxScoreDtoResponseFull());
        registry.addConverter(new BasketballBoxScoreSaveRequestToBasketballBoxScore());
        registry.addConverter(new GameDtoRequestSaveToGameSaveRequest());
        registry.addConverter(new GameSaveRequestToGame());
        registry.addConverter(new LivestreamDtoRequestSaveToLivestreamSaveRequest());
        registry.addConverter(new LivestreamToLivestreamDtoResponseFull());
        registry.addConverter(new PlayerDtoRequestSaveToPlayerSaveRequest());
        registry.addConverter(new PlayerSaveRequestToPlayer());
        registry.addConverter(new PlayerToPlayerDtoResponseFull());
        registry.addConverter(new TeamDtoRequestSaveToTeamSaveRequest());
        registry.addConverter(new TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest());
        registry.addConverter(new TeamInstanceToTeamInstanceDtoResponseFull());
        registry.addConverter(new TeamSaveRequestToTeam());
        registry.addConverter(new TeamScoreToGameDtoResponseTeamScore());
        registry.addConverter(new TeamToTeamDtoResponseFull());
        
        // graphql converters
        registry.addConverter(new BasketballBoxScoreToSaveBasketballBoxScoreResponse());
        registry.addConverter(new GameToGameGraphQLDto());
        registry.addConverter(new GameToSaveGameResponse());
        registry.addConverter(new LivestreamToEndLivestreamResponse());
        registry.addConverter(new LivestreamToLivestreamGraphQLDto());
        registry.addConverter(new LivestreamToSaveLivestreamResponse());
        registry.addConverter(new PlayerToPlayerGraphQLDto());
        registry.addConverter(new PlayerToSavePlayerResponse());
        registry.addConverter(new SaveBasketballBoxScoreInputToBasketballBoxScoreSaveRequest());
        registry.addConverter(new SaveGameInputToGameSaveRequest());
        registry.addConverter(new SaveLivestreamInputToLivestreamSaveRequest());
        registry.addConverter(new SavePlayerInputToPlayerSaveRequest());
        registry.addConverter(new SaveTeamInstanceInputToTeamInstanceSaveRequest());
        registry.addConverter(new TeamInstanceToSaveTeamInstanceResponse());
        registry.addConverter(new TeamInstanceToTeamInstanceGraphQLDto());
    }

    @Bean
    public CorsFilter corsFilter() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        CorsConfiguration config = configurationProperties.getCors();
        if (!CollectionUtils.isEmpty(config.getAllowedOrigins()) || !CollectionUtils.isEmpty(config.getAllowedOriginPatterns())) {
            source.registerCorsConfiguration("/api/**", config);
            source.registerCorsConfiguration("/graphql/**", config);
        }
        return new CorsFilter(source);
    }
}
