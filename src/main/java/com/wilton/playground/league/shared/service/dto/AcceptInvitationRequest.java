package com.wilton.playground.league.shared.service.dto;

import org.springframework.util.StringUtils;

public record AcceptInvitationRequest(Long invitationId, String token) {

    public boolean hasToken() {
        return StringUtils.hasText(token);
    }
}
