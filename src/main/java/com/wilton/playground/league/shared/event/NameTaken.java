package com.wilton.playground.league.shared.event;

import java.util.Set;
import java.util.UUID;

public record NameTaken(UUID eventId, Long communityId, Long memberId, Set<Long> teamIds, Long takenByUserId) {

    public NameTaken(Long communityId, Long memberId, Set<Long> teamIds, Long takenByUserId) {
        this(UUID.randomUUID(), communityId, memberId, teamIds, takenByUserId);
    }
}
