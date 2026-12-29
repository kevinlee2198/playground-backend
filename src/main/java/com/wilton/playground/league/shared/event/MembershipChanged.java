package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.UUID;

/**
 * One account's place in a league, group or organization changed.
 *
 * @param roleBefore null for somebody who has just come in
 * @param roleNow null for somebody who is out
 */
public record MembershipChanged(
        UUID eventId,
        CommunityKind kind,
        Long communityId,
        Long userId,
        MembershipRole roleBefore,
        MembershipRole roleNow,
        Long actorUserId) {

    public MembershipChanged(
            CommunityKind kind,
            Long communityId,
            Long userId,
            MembershipRole roleBefore,
            MembershipRole roleNow,
            Long actorUserId) {
        this(UUID.randomUUID(), kind, communityId, userId, roleBefore, roleNow, actorUserId);
    }

    public boolean joined() {
        return roleBefore == null;
    }

    public boolean ended() {
        return roleNow == null;
    }
}
