package com.wilton.playground.configuration;

import com.wilton.playground.core.controller.converter.GameFilterInputGraphQLDtoToQueryGameRequest;
import com.wilton.playground.core.controller.converter.GameToGameGraphQLDto;
import com.wilton.playground.core.controller.converter.PlayerToPlayerGraphQLDto;
import com.wilton.playground.core.controller.converter.SaveGameInputGraphQLDtoToGameSaveRequest;
import com.wilton.playground.core.controller.converter.SavePlayerInputGraphQLDtoToPlayerSaveRequest;
import com.wilton.playground.core.controller.converter.SaveTeamInputGraphQLDtoToTeamSaveRequest;
import com.wilton.playground.core.controller.converter.TeamInstanceToTeamGraphQLDto;
import com.wilton.playground.statistic.controller.converter.BasketballBoxScoreToBasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.controller.converter.SaveBasketballBoxScoreRequestGraphQLDtoToBasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.service.converter.BasketballBoxScoreSaveRequestToBasketballBoxScore;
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
        registry.addConverter(new BasketballBoxScoreToBasketballBoxScoreGraphQLDto());
        registry.addConverter(new BasketballBoxScoreSaveRequestToBasketballBoxScore());
        registry.addConverter(new GameFilterInputGraphQLDtoToQueryGameRequest());
        registry.addConverter(new GameToGameGraphQLDto());
        registry.addConverter(new PlayerToPlayerGraphQLDto());
        registry.addConverter(new SaveBasketballBoxScoreRequestGraphQLDtoToBasketballBoxScoreSaveRequest());
        registry.addConverter(new SaveGameInputGraphQLDtoToGameSaveRequest());
        registry.addConverter(new SavePlayerInputGraphQLDtoToPlayerSaveRequest());
        registry.addConverter(new SaveTeamInputGraphQLDtoToTeamSaveRequest());
        registry.addConverter(new TeamInstanceToTeamGraphQLDto());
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
