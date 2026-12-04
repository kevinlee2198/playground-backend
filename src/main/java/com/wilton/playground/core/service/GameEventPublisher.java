package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import reactor.core.publisher.Flux;

public interface GameEventPublisher {
    Flux<GameSubscriptionEvent> subscribe(Long gameId);

    void publish(GameSubscriptionEvent event);

    /**
     * Fires a Spring event immediately and registers the event to be published to the Reactor Sink
     * after the current transaction commits. This ensures subscribers only receive events for
     * changes that were actually persisted. It is {@code publishEvent} plus {@link #pushAfterCommit}.
     */
    void publishAfterCommit(GameSubscriptionEvent event);

    void pushAfterCommit(GameSubscriptionEvent event);

    /**
     * Tells open game pages that the league result of {@code gameId} changed without a status event of its
     * own (report, re-report, dispute, forfeit). Publishes a {@code GameResultChangedEvent} through
     * {@link #publishAfterCommit}.
     */
    void publishResultChanged(Long gameId);
}
