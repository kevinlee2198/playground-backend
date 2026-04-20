package com.wilton.playground.league.shared.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cross-PR orchestration contract: creates a {@code LeaguePlayer} row when an invitation is
 * accepted. The real implementation lands in PR 5 (competition services). In PR 4 no bean
 * implements this interface, so Spring injects the no-op default and the invitation flow
 * completes with an explicit log entry.
 */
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
