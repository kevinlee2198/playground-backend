package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import reactor.core.publisher.Flux;

public interface ChatEventPublisher {
    /**
     * Subscribe to chat events for a user
     * @param principal playground user
     * @return
     */
    Flux<ChatEvent> events(PlaygroundPrincipal principal);

    void publish(ChatEvent event);
}
