package com.wilton.playground.league.shared.controller.dto.error;

import com.wilton.playground.league.shared.domain.OwnerType;

public record InvitationOwnerNotFoundError(String message, OwnerType ownerType, Long ownerId) {}
