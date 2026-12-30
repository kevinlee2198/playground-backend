package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.Invitation;
import java.time.Instant;

public record InvitationGraphQLDto(Long id, Long communityId, Long inviteeUserId, Long invitedById, Instant sentAt) {

    public static InvitationGraphQLDto of(Invitation invitation) {
        return new InvitationGraphQLDto(
                invitation.getId(),
                invitation.getCommunityId(),
                invitation.getInviteeUserId(),
                invitation.getInvitedById(),
                invitation.getSentAt());
    }

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
