package com.wilton.playground.league.shared.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Default no-op beans for the cross-PR orchestration facades. PR 4 ships these so the invitation
 * flow can be wired end-to-end before PR 5 (competition) and PR 8 (casual) land the real
 * implementations. The conditional annotation lets those later PRs register concrete {@code
 * @Service} beans that transparently take over.
 */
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
