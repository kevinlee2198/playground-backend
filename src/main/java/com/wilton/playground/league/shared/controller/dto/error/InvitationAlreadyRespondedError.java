package com.wilton.playground.league.shared.controller.dto.error;

import com.wilton.playground.league.shared.domain.InvitationStatus;

public record InvitationAlreadyRespondedError(String message, Long invitationId, InvitationStatus currentStatus) {}
