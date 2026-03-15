package com.wilton.playground.core.controller.dto.event;

import java.time.Instant;

public record GameParticipantRemovedEventGraphQLDto(Long gameId, Instant occurredAt, Long participantId)
        implements GameSubscriptionEventGraphQLDto {}
