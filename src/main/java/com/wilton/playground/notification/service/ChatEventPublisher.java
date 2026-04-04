package com.wilton.playground.notification.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Flux;

public interface ChatEventPublisher {
    /**
     * Subscribe to chat events for a user
     * @param principal playground user
     * @return
     */
    Flux<ChatEvent> events(PlaygroundPrincipal principal);

    void publish(ChatEvent event);

    default void publishAfterCommit(ChatEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(event);
            }
        });
    }
}
