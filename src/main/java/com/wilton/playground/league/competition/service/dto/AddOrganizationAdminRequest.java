package com.wilton.playground.league.competition.service.dto;

/**
 * Service-level request to add a user as an Organization admin. Exactly one of {@code userId} or
 * {@code email} is non-null (the controller's {@code @oneOf} input enforces this; the service
 * re-validates as a safety net). Email path creates a {@code SENT} invitation targeted at the
 * email address — actual admin row is only created on accept (§3.2 + §3.16).
 */
public record AddOrganizationAdminRequest(Long organizationId, Long userId, String email) {

    public boolean isDirectAdd() {
        return userId != null;
    }
}
