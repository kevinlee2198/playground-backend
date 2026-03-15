package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public record GameParticipantRemovedEvent(Long gameId, Instant occurredAt, Long participantId)
        implements GameSubscriptionEvent {}
