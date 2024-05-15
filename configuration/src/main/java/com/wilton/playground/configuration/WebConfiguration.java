package com.wilton.playground.configuration;

import com.wilton.playground.api.graphql.game.converter.AbstractScoreToScoreGraphQLDto;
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
import com.wilton.playground.api.graphql.query.converter.QueryOrderInputToQueryOrder;
import com.wilton.playground.api.graphql.statistic.converter.BasketballBoxScoreToBasketballBoxScoreGraphQLDto;
import com.wilton.playground.api.graphql.statistic.converter.BasketballBoxScoreToSaveBasketballBoxScoreResponse;
import com.wilton.playground.api.graphql.statistic.converter.SaveBasketballBoxScoreInputToBasketballBoxScoreSaveRequest;
import com.wilton.playground.game.converter.GameSaveRequestToGame;
import com.wilton.playground.game.converter.InternalPointBasedGameTeamScoreToTeamScore;
import com.wilton.playground.game.converter.PlayerSaveRequestToPlayer;
import com.wilton.playground.game.converter.QueryOrderToSortOrder;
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
        registry.addConverter(new BasketballBoxScoreSaveRequestToBasketballBoxScore());
        registry.addConverter(new GameSaveRequestToGame());
        registry.addConverter(new PlayerSaveRequestToPlayer());
        registry.addConverter(new TeamSaveRequestToTeam());
        
        // graphql converters
        registry.addConverter(new AbstractScoreToScoreGraphQLDto());
        registry.addConverter(new BasketballBoxScoreToBasketballBoxScoreGraphQLDto());
        registry.addConverter(new BasketballBoxScoreToSaveBasketballBoxScoreResponse());
        registry.addConverter(new GameToGameGraphQLDto());
        registry.addConverter(new GameToSaveGameResponse());
        registry.addConverter(new InternalPointBasedGameTeamScoreToTeamScore());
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
        registry.addConverter(new QueryOrderInputToQueryOrder());
        registry.addConverter(new QueryOrderToSortOrder());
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
