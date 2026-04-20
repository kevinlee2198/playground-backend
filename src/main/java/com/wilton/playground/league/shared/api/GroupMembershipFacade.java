package com.wilton.playground.league.shared.api;

import com.wilton.playground.league.casual.domain.GroupRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cross-PR orchestration contract: creates or reactivates a {@code GroupMembership} row when an
 * invitation is accepted. The real implementation lands in PR 8 (casual services). In PR 4 no
 * bean implements this interface, so Spring injects the no-op default and the invitation flow
 * completes with an explicit log entry.
 */
public interface GroupMembershipFacade {

    Logger LOG = LoggerFactory.getLogger(GroupMembershipFacade.class);

    default void createOrReactivate(long groupId, long userId, GroupRole role, long invitedById) {
        LOG.warn(
                "GroupMembershipFacade impl not wired; skipping membership creation"
                        + " (groupId={}, userId={}, role={}, invitedById={})",
                groupId,
                userId,
                role,
                invitedById);
    }
}
