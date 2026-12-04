package com.wilton.playground.league.shared.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class LeagueFacadeDefaultConfiguration {

    @Bean
    @ConditionalOnMissingBean(LeagueMembershipFacade.class)
    public LeagueMembershipFacade noopLeagueMembershipFacade() {
        return new LeagueMembershipFacade() {};
    }

    @Bean
    @ConditionalOnMissingBean(GroupMembershipFacade.class)
    public GroupMembershipFacade noopGroupMembershipFacade() {
        return new GroupMembershipFacade() {};
    }

    @Bean
    @ConditionalOnMissingBean(LeaguePlayerFacade.class)
    public LeaguePlayerFacade noopLeaguePlayerFacade() {
        return new LeaguePlayerFacade() {};
    }
}
