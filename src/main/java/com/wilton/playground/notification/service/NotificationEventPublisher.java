package com.wilton.playground.notification.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Flux;

public interface NotificationEventPublisher {
    Flux<NotificationEvent> events(PlaygroundPrincipal principal);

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
