package com.wilton.playground.league.competition.service.dto;

public record AddOrganizationAdminRequest(Long organizationId, Long userId, String email) {

    public boolean isDirectAdd() {
        return userId != null;
    }
}
