package com.wilton.playground.league.competition.controller.dto;

public record AddOrganizationAdminInputGraphQLDto(
        Long organizationId, AddOrganizationAdminRecipientInputGraphQLDto recipient) {}
