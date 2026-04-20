package com.wilton.playground.league.shared.service.dto;

/**
 * A single invitation recipient. Exactly one of {@code userId} or {@code email} is populated —
 * the GraphQL {@code @oneOf} on the input enforces this at the schema layer; the service layer
 * trusts that contract.
 */
public record InvitationRecipient(Long userId, String email) {

    /** Returns a stable string key for dedupe logging ({@code user:123} or {@code email:a@b.c}). */
    public String dedupeKey() {
        if (userId != null) {
            return "user:" + userId;
        }
        return "email:" + (email == null ? "" : email.toLowerCase());
    }
}
