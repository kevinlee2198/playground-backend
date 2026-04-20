package com.wilton.playground.league.competition.service.dto;

public record UpdateOrganizationRequest(
        Long organizationId, String name, String description, Long logoResourceId, Long expectedVersion) {}
