package com.wilton.playground.core.service;

import com.wilton.playground.common.shared.AthleteStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import reactor.core.publisher.Flux;

public interface GameEventPublisher {
    Flux<GameSubscriptionEvent> subscribe(Long gameId, Long subscriberId);

    /**
     * Tells subscribers, after the current transaction commits, that the game changed: one event per game and
     * transaction, however often it is called. Every change to what a read of the game returns, other than its
     * statistics, must call it, and only when the change is real. The transaction raises the game's revision once, as
     * its last statement. A game read for the event already has the new revision, and so does a {@code Game} that the
     * transaction had loaded, once it has committed. Fails without a transaction.
     */
    void pushGameChanged(Long gameId);

    /**
     * Sends every current row of {@code category} to subscribers after the current transaction commits. {@code rows} is
     * read when the first subscriber needs it, on that subscriber's thread and outside the transaction; all subscribers
     * get the same list, so nobody may change it. Does not raise the game's revision. Fails without a transaction.
     */
    void pushStatsChanged(Long gameId, StatCategory category, Supplier<List<? extends AthleteStats>> rows);

    /**
     * Has every game {@code userId} is subscribed to read again for them, and for nobody else, after the current
     * transaction commits and before the transaction's other events. Statistics events ask no permission, so every
     * change that can take the sight of a game from a person without changing the game must call it. Does not raise a
     * revision and runs no statement of its own. Fails without a transaction.
     */
    void pushRoleLost(Long userId);

    /**
     * Has every subscriber of these games, signed in or not, read the game again, after the current transaction commits
     * and before the transaction's other events. For a change to who may see the games, or do something in them,
     * without changing the games themselves, such as a league that closes. Does not raise a revision, takes no lock and
     * runs no statement of its own. Fails without a transaction.
     */
    void pushAudienceChanged(Collection<Long> gameIds);
}
