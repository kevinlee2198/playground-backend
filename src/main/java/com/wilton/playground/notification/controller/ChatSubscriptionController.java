package com.wilton.playground.notification.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
class ChatSubscriptionController {
    private final ChatEventPublisher eventPublisher;
    private final ChatMessageService chatMessageService;
    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;

    @Autowired
    ChatSubscriptionController(
            ChatEventPublisher eventPublisher,
            ChatMessageService chatMessageService,
            ChatRoomService chatRoomService,
            ConversionService conversionService) {
        this.eventPublisher = eventPublisher;
        this.chatMessageService = chatMessageService;
        this.chatRoomService = chatRoomService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatEvent> chatEvents(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher.events(principal);
    }

    @SchemaMapping(typeName = "ChatEvent", field = "unreadChatRoomCount")
    public int unreadChatRoomCount(@ContextValue PlaygroundPrincipal principal) {
        return chatRoomService.countUnreadRooms(principal);
    }

    @SchemaMapping(typeName = "ChatRoomMemberAddedEvent", field = "member")
    public ChatRoomMemberGraphQLDto member(ChatRoomMemberAddedEvent event) {
        return conversionService.convert(event.member(), ChatRoomMemberGraphQLDto.class);
    }

    @BatchMapping(typeName = "ChatRoomEvent", field = "chatRoom")
    public Map<ChatRoomEvent, ChatRoomGraphQLDto> chatRoom(
            List<ChatRoomEvent> events, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> chatRoomIds = events.stream().map(ChatRoomEvent::chatRoomId).collect(Collectors.toSet());
        Map<Long, ChatRoom> roomsById = chatRoomService.findRoomsWhereMember(chatRoomIds, principal.id());
        Map<ChatRoomEvent, ChatRoomGraphQLDto> response = new HashMap<>();
        for (ChatRoomEvent event : events) {
            ChatRoom chatRoom = roomsById.get(event.chatRoomId());
            if (chatRoom != null) {
                response.put(event, conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
            }
        }
        return response;
    }

    @BatchMapping(typeName = "ChatMessageEvent", field = "chatMessage")
    public Map<ChatMessageEvent, ChatMessageGraphQLDto> chatMessage(
            List<ChatMessageEvent> events, @ContextValue PlaygroundPrincipal principal) {
        Map<Long, List<ChatMessageEvent>> eventsByMessageId = events.stream()
                .filter(event -> event.chatMessageId() != null)
                .collect(Collectors.groupingBy(ChatMessageEvent::chatMessageId));
        Map<ChatMessageEvent, ChatMessageGraphQLDto> response = new HashMap<>();
        chatMessageService
                .findMessagesWhereMember(eventsByMessageId.keySet(), principal.id())
                .forEach((id, message) -> {
                    ChatMessageGraphQLDto chatMessage = conversionService.convert(message, ChatMessageGraphQLDto.class);
                    eventsByMessageId.get(id).forEach(event -> response.put(event, chatMessage));
                });
        return response;
    }
}
