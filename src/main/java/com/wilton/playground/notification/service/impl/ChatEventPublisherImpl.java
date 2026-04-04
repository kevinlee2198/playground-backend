package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.repository.ChatRoomRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
public class ChatEventPublisherImpl implements ChatEventPublisher {
    private final Map<String, Sinks.Many<ChatEvent>> SINKS = new ConcurrentHashMap<>();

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
        Optional<ChatRoom> chatRoomOptional = chatRoomRepository.findById(event.getChatRoomId());
        chatRoomOptional.ifPresent(chatRoom -> chatRoom.getMembers()
                .forEach(member -> sink(member.getUser().getId()).tryEmitNext(event)));
    }

    private Sinks.Many<ChatEvent> sink(String userId) {
        return SINKS.computeIfAbsent(userId, id -> Sinks.many().multicast().onBackpressureBuffer());
    }

    private void cleanupIfEmpty(String userId) {
        Sinks.Many<ChatEvent> sink = SINKS.get(userId);
        if (sink != null && sink.currentSubscriberCount() == 0) {
            SINKS.remove(userId);
        }
    }
}
