package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomReadEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Service
class ChatEventPublisherImpl implements ChatEventPublisher {
    private static final int BUFFER_SIZE = 256;

    private final ConcurrentMap<Long, SinkEntry> sinks = new ConcurrentHashMap<>();

    private final ChatRoomMemberRepository chatRoomMemberRepository;

    @Autowired
    ChatEventPublisherImpl(ChatRoomMemberRepository chatRoomMemberRepository) {
        this.chatRoomMemberRepository = chatRoomMemberRepository;
    }

    @Override
    public Flux<ChatEvent> events(PlaygroundPrincipal principal) {
        return Flux.defer(() -> join(principal.id()).asFlux().doFinally(_ -> leave(principal.id())));
    }

    @Override
    @Transactional(readOnly = true)
    public void publish(ChatEvent event) {
        recipientIds(event).forEach(userId -> emit(sink(userId), event));
    }

    private Set<Long> recipientIds(ChatEvent event) {
        if (event instanceof ChatRoomReadEvent read) {
            return Set.of(read.userId());
        }
        Set<Long> recipientIds = new HashSet<>(chatRoomMemberRepository.findUserIdsByChatRoomId(event.chatRoomId()));
        if (event instanceof ChatRoomMemberRemovedEvent removed) {
            recipientIds.add(removed.userId());
        }
        return recipientIds;
    }

    private void emit(Sinks.Many<ChatEvent> sink, ChatEvent event) {
        // A Sinks.many() sink refuses an emit from a second thread while one is in progress (FAIL_NON_SERIALIZED),
        // losing the event; publishes arrive from separate after-commit threads, so they take turns.
        synchronized (sink) {
            sink.tryEmitNext(event);
        }
    }

    private Sinks.Many<ChatEvent> sink(Long userId) {
        return sinks.computeIfAbsent(userId, _ -> new SinkEntry(newSink(), 0)).sink();
    }

    private Sinks.Many<ChatEvent> join(Long userId) {
        return sinks.compute(userId, (_, entry) -> {
                    if (entry == null) {
                        return new SinkEntry(newSink(), 1);
                    }
                    return new SinkEntry(entry.sink(), entry.subscribers() + 1);
                })
                .sink();
    }

    private void leave(Long userId) {
        sinks.compute(
                userId,
                (_, entry) -> entry.subscribers() == 1 ? null : new SinkEntry(entry.sink(), entry.subscribers() - 1));
    }

    private static Sinks.Many<ChatEvent> newSink() {
        return Sinks.many().multicast().onBackpressureBuffer(BUFFER_SIZE, false);
    }

    private record SinkEntry(Sinks.Many<ChatEvent> sink, int subscribers) {}
}
