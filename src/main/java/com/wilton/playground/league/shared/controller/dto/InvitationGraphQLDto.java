package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.time.Instant;

/**
 * {@code ownerId} and the {@code *UserId} components are Java-only carriers for the {@code owner} and user field
 * batch mappings; the schema exposes the objects instead.
 *
 * <p>Equality is identity, not the record's value equality (C3): this DTO is a {@code @BatchMapping} key reachable
 * from {@code notificationEvents}, and two pushes of the same row on one subscription must not share a cached
 * {@code owner}.
 */
public record InvitationGraphQLDto(
        Long id,
        OwnerType ownerType,
        Long ownerId,
        String email,
        Long inviteeUserId,
        Long invitedByUserId,
        MembershipRole role,
        InvitationStatus status,
        Long acceptedByUserId,
        Instant expiresAt,
        Instant sentAt,
        Instant lastEventAt) {

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
