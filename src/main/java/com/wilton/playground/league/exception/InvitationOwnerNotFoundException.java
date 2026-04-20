package com.wilton.playground.league.exception;

import com.wilton.playground.league.shared.domain.OwnerType;

/**
 * Thrown when an invitation operation references an owning aggregate (League or Group) that
 * cannot be found. In PR 4 this exception is used before aggregate-specific not-found exceptions
 * are introduced; later PRs may narrow to {@code LeagueNotFoundException} / {@code
 * GroupNotFoundException}.
 */
public class InvitationOwnerNotFoundException extends RuntimeException {

    private final OwnerType ownerType;
    private final Long ownerId;

    public InvitationOwnerNotFoundException(OwnerType ownerType, Long ownerId) {
        super(ownerType + " " + ownerId + " not found");
        this.ownerType = ownerType;
        this.ownerId = ownerId;
    }

    public OwnerType getOwnerType() {
        return ownerType;
    }

    public Long getOwnerId() {
        return ownerId;
    }
}
