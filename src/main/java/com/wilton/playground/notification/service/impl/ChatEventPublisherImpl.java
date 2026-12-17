package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class ChatEventPublisherImpl implements ChatEventPublisher {
    private final Map<Long, Sinks.Many<ChatEvent>> SINKS = new ConcurrentHashMap<>();

    private final ChatRoomRepository chatRoomRepository;

    @Autowired
    public ChatEventPublisherImpl(ChatRoomRepository chatRoomRepository) {
        this.chatRoomRepository = chatRoomRepository;
    }

    @Override
    public Flux<ChatEvent> events(PlaygroundPrincipal principal) {
        return sink(principal.id()).asFlux().doFinally(signal -> cleanupIfEmpty(principal.id()));
    }

    @Override
    @Transactional(readOnly = true)
    public void publish(ChatEvent event) {
        Set<Long> recipientIds = new HashSet<>();
        chatRoomRepository
                .findById(event.getChatRoomId())
                .ifPresent(chatRoom -> chatRoom.getMembers()
                        .forEach(member -> recipientIds.add(member.getUser().getId())));
        if (event instanceof ChatRoomMemberRemovedEvent removed) {
            recipientIds.add(removed.getUserId());
        }
        recipientIds.forEach(userId -> emit(sink(userId), event));
    }

    private void emit(Sinks.Many<ChatEvent> sink, ChatEvent event) {
        // A Sinks.many() sink refuses an emit from a second thread while one is in progress (FAIL_NON_SERIALIZED),
        // losing the event; publishes arrive from separate after-commit threads, so they take turns.
        synchronized (sink) {
            sink.tryEmitNext(event);
        }
    }

    private Sinks.Many<ChatEvent> sink(Long userId) {
        return SINKS.computeIfAbsent(userId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }

    private void cleanupIfEmpty(Long userId) {
        Sinks.Many<ChatEvent> sink = SINKS.get(userId);
        if (sink != null && sink.currentSubscriberCount() == 0) {
            SINKS.remove(userId);
        }
    }
}
