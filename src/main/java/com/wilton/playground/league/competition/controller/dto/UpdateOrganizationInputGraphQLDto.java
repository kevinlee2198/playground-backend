package com.wilton.playground.league.competition.controller.dto;

public record UpdateOrganizationInputGraphQLDto(
        Long organizationId, String name, String description, Long logoResourceId, Long expectedVersion) {}
