package com.wilton.playground.league.shared.api;

import com.wilton.playground.league.competition.domain.LeagueRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public interface LeagueMembershipFacade {

    Logger LOG = LoggerFactory.getLogger(LeagueMembershipFacade.class);

    default void createOrReactivate(long leagueId, long userId, LeagueRole role, long invitedById) {
        LOG.warn(
                "LeagueMembershipFacade impl not wired; skipping membership creation"
                        + " (leagueId={}, userId={}, role={}, invitedById={})",
                leagueId,
                userId,
                role,
                invitedById);
    }
}
