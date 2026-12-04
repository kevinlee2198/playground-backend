package com.wilton.playground.league.shared.service.dto;

public record AcceptInvitationRequest(Long invitationId, String token) {

    public boolean hasToken() {
        return token != null && !token.isBlank();
    }
}
