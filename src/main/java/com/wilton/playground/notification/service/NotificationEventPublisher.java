package com.wilton.playground.notification.service;

import com.wilton.playground.common.live.LiveEvents;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Flux;

public interface NotificationEventPublisher {
    /**
     * An event without a notification, then the person's events, delivered as {@link LiveEvents#subscribe} says.
     */
    Flux<NotificationEvent> subscribe(Long userId);

    void publish(NotificationEvent event);

    default void publishAfterCommit(NotificationEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(event);
            }
        });
    }
}
