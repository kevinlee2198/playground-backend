package com.wilton.playground.league.shared.service.dto;

/**
 * Service-level request for {@code InvitationService.acceptInvitation}. Exactly one of
 * {@code invitationId} or {@code token} is non-null (the GraphQL {@code @oneOf} on the input
 * enforces this at the schema layer).
 */
public record AcceptInvitationRequest(Long invitationId, String token) {

    public boolean hasToken() {
        return token != null && !token.isBlank();
    }
}
