package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.shared.domain.DepartureReason;

public record OrganizationAdminRemovedEvent(
        Long organizationId, Long userId, Long removedById, DepartureReason reason) {}
