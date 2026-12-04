package com.wilton.playground.league.shared.service.dto;

public record InvitationRecipient(Long userId, String email) {

    public String dedupeKey() {
        if (userId != null) {
            return "user:" + userId;
        }
        return "email:" + (email == null ? "" : email.toLowerCase());
    }
}
