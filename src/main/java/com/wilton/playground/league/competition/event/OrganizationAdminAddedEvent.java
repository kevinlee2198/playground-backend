package com.wilton.playground.league.competition.event;

public record OrganizationAdminAddedEvent(Long organizationId, Long userId, Long addedById) {}
