package com.wilton.playground.core.service;

import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Flux;

public interface GameEventPublisher {
    Flux<GameSubscriptionEvent> subscribe(Long gameId);

    void publish(GameSubscriptionEvent event);

    /**
     * Registers the event to be published after the current transaction commits.
     * This ensures subscribers only receive events for changes that were actually persisted.
     */
    default void publishAfterCommit(GameSubscriptionEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(event);
            }
        });
    }
}
