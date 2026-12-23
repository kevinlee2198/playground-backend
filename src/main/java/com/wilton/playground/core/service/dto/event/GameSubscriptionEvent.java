package com.wilton.playground.core.service.dto.event;

import java.time.Instant;

public sealed interface GameSubscriptionEvent
        permits GameSubscriptionStartedEvent,
                GameStartedEvent,
                GameEndedEvent,
                GameResultsFinalizedEvent,
                GameResultsUnfinalizedEvent,
                GameResultChangedEvent,
                GameCancelledEvent,
                GameScoreUpdatedEvent,
                GameParticipantAddedEvent,
                GameParticipantRemovedEvent,
                TeamRosterUpdatedEvent,
                BasketballStatsSavedEvent {
    Long gameId();

    Instant occurredAt();
}
