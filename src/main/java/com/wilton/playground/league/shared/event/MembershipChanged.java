package com.wilton.playground.league.shared.event;

import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Objects;
import java.util.UUID;

public record MembershipChanged(
        UUID eventId,
        CommunityKind kind,
        Long communityId,
        Long userId,
        MembershipRole roleBefore,
        MembershipRole roleNow,
        Long actorUserId) {

    public MembershipChanged {
        Objects.requireNonNull(userId, "Nobody is told about a member without an account");
    }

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
