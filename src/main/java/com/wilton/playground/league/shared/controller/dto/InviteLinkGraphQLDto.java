package com.wilton.playground.league.shared.controller.dto;

import com.wilton.playground.league.shared.domain.InviteLink;
import java.time.Instant;

public record InviteLinkGraphQLDto(Long id, Instant expiresAt) {

    public static InviteLinkGraphQLDto of(InviteLink link) {
        return new InviteLinkGraphQLDto(link.getId(), link.getExpiresAt());
    }
}
