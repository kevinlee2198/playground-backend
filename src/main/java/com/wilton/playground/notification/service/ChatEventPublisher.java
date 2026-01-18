package com.wilton.playground.notification.service;

import com.wilton.playground.notification.service.dto.event.ChatEvent;
import reactor.core.publisher.Flux;

public interface ChatEventPublisher {
    Flux<ChatEvent> events(Long chatRoomId);

    void publish(ChatEvent event);
}
