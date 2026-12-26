package com.wilton.playground.core.service;

import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.util.List;
import java.util.function.Supplier;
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
     * publishes. A game read for the event already has the new revision, and so does a {@code Game} that the
     * transaction had loaded, once it has committed. Every change to what a read of the game returns, other than its
     * statistics, must send such an event. Fails without a transaction.
     */
    void pushAfterCommit(GameSubscriptionEvent event);

    /**
     * Tells open game pages that the league result of {@code gameId} changed without a status event of its
     * own (report, re-report, dispute, forfeit). Publishes a {@code GameResultChangedEvent} through
     * {@link #publishAfterCommit}.
     */
    void publishResultChanged(Long gameId);

    /**
     * Tells open game pages to read {@code gameId} again, for a change that no more specific event describes. Call it
     * only when the change is real. Sends a {@code GameUpdatedEvent} through {@link #pushAfterCommit}, one per game and
     * transaction however often it is called; no application event.
     */
    void pushGameUpdated(Long gameId);

    /**
     * Sends every current row of {@code category} to subscribers after the current transaction commits. {@code rows} is
     * read when the first subscriber needs it, on that subscriber's thread and outside the transaction; all subscribers
     * get the same list, so nobody may change it. Does not raise the game's revision. Fails without a transaction.
     */
    void pushStatsChanged(Long gameId, StatCategory category, Supplier<List<? extends PlayerStats>> rows);
}
