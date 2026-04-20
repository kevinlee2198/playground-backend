package com.wilton.playground.league.shared.api;

import com.wilton.playground.league.competition.domain.LeagueRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cross-PR orchestration contract: creates or reactivates a {@code LeagueMembership} row when an
 * invitation is accepted. The real implementation lands in PR 5 (competition services). In PR 4
 * no bean implements this interface, so Spring injects the no-op default and the invitation flow
 * completes with an explicit log entry.
 */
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
