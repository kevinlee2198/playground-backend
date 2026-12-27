package com.wilton.playground.notification.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomEvent;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.publisher.Flux;

public interface ChatEventPublisher {
    Flux<ChatEvent> events(PlaygroundPrincipal principal);

    void publish(ChatRoomEvent event);

    default void publishAfterCommit(ChatRoomEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    publish(event);
                }
            }
        });
    }
}
