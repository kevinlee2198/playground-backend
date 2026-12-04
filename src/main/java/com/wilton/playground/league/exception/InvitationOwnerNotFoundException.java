package com.wilton.playground.league.exception;

import com.wilton.playground.league.shared.domain.OwnerType;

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
