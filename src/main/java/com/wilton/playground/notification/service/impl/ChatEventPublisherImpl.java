package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.live.LiveEvents;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.repository.ChatRoomMemberRepository;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatEventsStartedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomReadEvent;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

@Service
class ChatEventPublisherImpl implements ChatEventPublisher {
    private final LiveEvents<Long, ChatEvent> liveEvents = new LiveEvents<>();

    private final ChatRoomMemberRepository chatRoomMemberRepository;

    @Autowired
    ChatEventPublisherImpl(ChatRoomMemberRepository chatRoomMemberRepository) {
        this.chatRoomMemberRepository = chatRoomMemberRepository;
    }

    @Override
    public Flux<ChatEvent> events(PlaygroundPrincipal principal) {
        return liveEvents.subscribe(principal.id(), new ChatEventsStartedEvent());
    }

    @Override
    @Transactional(readOnly = true)
    public void publish(ChatRoomEvent event) {
        recipientIds(event).forEach(userId -> liveEvents.publish(userId, event));
    }

    private Set<Long> recipientIds(ChatRoomEvent event) {
        if (event instanceof ChatRoomReadEvent read) {
            return Set.of(read.userId());
        }
        Set<Long> recipientIds = new HashSet<>(chatRoomMemberRepository.findUserIdsByChatRoomId(event.chatRoomId()));
        if (event instanceof ChatRoomMemberRemovedEvent removed) {
            recipientIds.add(removed.userId());
        }
        return recipientIds;
    }
}
