package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import reactor.core.publisher.Flux;

public interface GameEventPublisher {
    /**
     * The game's events from the moment the returned flux is subscribed to: once {@code Flux.subscribe} has returned,
     * no event is missed. Events wait while the subscriber has no demand; one that falls 256 events behind gets those
     * and then an overflow error, never a gap, and the game's other subscribers are not held up.
     */
    Flux<GameSubscriptionEvent> subscribe(Long gameId);

    /**
     * Fires a Spring event immediately and registers the event to be published to the Reactor Sink
     * after the current transaction commits. This ensures subscribers only receive events for
     * changes that were actually persisted. It is {@code publishEvent} plus {@link #pushAfterCommit}.
     */
    void publishAfterCommit(GameSubscriptionEvent event);

    /**
     * Sends the event to subscribers after the current transaction commits. When the event is about the game itself, not
     * its statistics, the transaction raises the game's revision as its last statement, once however many events it
     * publishes, so a game read for the event already has the new revision. A change to a game that sends no event does
     * not raise it. Fails without a transaction.
     */
    void pushAfterCommit(GameSubscriptionEvent event);

    /**
     * Tells open game pages that the league result of {@code gameId} changed without a status event of its
     * own (report, re-report, dispute, forfeit). Publishes a {@code GameResultChangedEvent} through
     * {@link #publishAfterCommit}.
     */
    void publishResultChanged(Long gameId);
}
