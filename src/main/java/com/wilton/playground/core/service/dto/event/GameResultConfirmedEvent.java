package com.wilton.playground.core.service.dto.event;

import java.util.UUID;

public record GameResultConfirmedEvent(UUID eventId, Long gameId, Long leagueId, Long confirmedById) {

    public GameResultConfirmedEvent(Long gameId, Long leagueId, Long confirmedById) {
        this(UUID.randomUUID(), gameId, leagueId, confirmedById);
    }
}
