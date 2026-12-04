package com.wilton.playground.league.shared.api;

import com.wilton.playground.league.casual.domain.GroupRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
