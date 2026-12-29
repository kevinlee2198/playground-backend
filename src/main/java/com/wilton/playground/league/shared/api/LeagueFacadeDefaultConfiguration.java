package com.wilton.playground.league.shared.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class LeagueFacadeDefaultConfiguration {

    @Bean
    @ConditionalOnMissingBean(LeaguePlayerFacade.class)
    public LeaguePlayerFacade noopLeaguePlayerFacade() {
        return new LeaguePlayerFacade() {};
    }
}
