package com.wilton.playground.notification.service.impl;

import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class ChatEventPublisherImpl implements ChatEventPublisher {
    private final Map<Long, Sinks.Many<ChatEvent>> SINKS = new ConcurrentHashMap<>();

    @Override
    public Flux<ChatEvent> events(Long chatRoomId) {
        return sink(chatRoomId).asFlux().doFinally(signal -> cleanupIfEmpty(chatRoomId));
    }

    @Override
    public void publish(ChatEvent event) {
        sink(event.getChatRoomId()).tryEmitNext(event);
    }

    private Sinks.Many<ChatEvent> sink(Long chatRoomId) {
        return SINKS.computeIfAbsent(chatRoomId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }

    private void cleanupIfEmpty(Long chatRoomId) {
        Sinks.Many<ChatEvent> sink = SINKS.get(chatRoomId);
        if (sink != null && sink.currentSubscriberCount() == 0) {
            SINKS.remove(chatRoomId);
        }
    }
}
