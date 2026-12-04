package com.wilton.playground.league.shared.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public interface LeaguePlayerFacade {

    Logger LOG = LoggerFactory.getLogger(LeaguePlayerFacade.class);

    default void createOrReactivate(long leagueId, long userId, String displayName) {
        LOG.warn(
                "LeaguePlayerFacade impl not wired; skipping player creation"
                        + " (leagueId={}, userId={}, displayName={})",
                leagueId,
                userId,
                displayName);
    }
}
