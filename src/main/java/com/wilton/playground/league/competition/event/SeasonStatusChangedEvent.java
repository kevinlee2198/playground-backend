package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.SeasonStatus;
import java.util.UUID;

public record SeasonStatusChangedEvent(
        UUID eventId,
        Long seasonId,
        Long leagueId,
        SeasonStatus previousStatus,
        SeasonStatus newStatus,
        Long changedById) {

    public SeasonStatusChangedEvent(
            Long seasonId, Long leagueId, SeasonStatus previousStatus, SeasonStatus newStatus, Long changedById) {
        this(UUID.randomUUID(), seasonId, leagueId, previousStatus, newStatus, changedById);
    }
}
