package com.wilton.playground.core.service.dto.event;

public sealed interface GameSubscriptionEvent
        permits GameSubscriptionStartedEvent,
                GameChangedEvent,
                GameStatsChangedEvent,
                GameSubscriberRoleLostEvent,
                GameAudienceChangedEvent {
    Long gameId();
}
