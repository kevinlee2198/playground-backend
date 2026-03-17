package com.wilton.playground.core.controller.dto.event;

import com.wilton.playground.common.core.ParticipationType;
import java.time.Instant;

public record GameParticipantAddedEventGraphQLDto(
        Long gameId, Instant occurredAt, Long participantId, ParticipationType participationType)
        implements GameSubscriptionEventGraphQLDto {}
