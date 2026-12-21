package com.wilton.playground.league.shared.service.dto;

import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;

public record AcceptInvitationRequest(
        Long invitationId, @Nullable String token) {

    public boolean hasToken() {
        return StringUtils.hasText(token);
    }
}
