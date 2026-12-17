package com.wilton.playground.notification.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberRemovedEventGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
public class ChatSubscriptionController {
    private final ChatEventPublisher eventPublisher;
    private final ChatMessageService chatMessageService;
    private final ChatRoomService chatRoomService;
    private final ConversionService conversionService;

    @Autowired
    public ChatSubscriptionController(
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
    public Flux<ChatEventGraphQLDto> chatEvents(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(principal)
                .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
    }

    @BatchMapping(typeName = "ChatEvent", field = "chatRoom")
    public Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> chatRoom(
            List<ChatEventGraphQLDto> chatEvents, @ContextValue PlaygroundPrincipal principal) {
        Map<Long, List<ChatEventGraphQLDto>> chatRoomIdToChatEvents = new HashMap<>();
        for (ChatEventGraphQLDto chatEvent : chatEvents) {
            if (chatEvent instanceof ChatRoomMemberRemovedEventGraphQLDto removed
                    && removed.getUserId().equals(principal.id())) {
                continue;
            }
            chatRoomIdToChatEvents
                    .computeIfAbsent(chatEvent.getChatRoomId(), _ -> new ArrayList<>())
                    .add(chatEvent);
        }

        Scrollable scrollable = Scrollable.unbounded();
        Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> response = new HashMap<>();
        boolean hasNext;
        do {
            Window<ChatRoom> window =
                    chatRoomService.getChatRooms(chatRoomIdToChatEvents.keySet(), scrollable, principal);
            for (ChatRoom chatRoom : window) {
                ChatRoomGraphQLDto chatRoomGraphQLDto = conversionService.convert(chatRoom, ChatRoomGraphQLDto.class);
                chatRoomIdToChatEvents.get(chatRoom.getId()).forEach(event -> response.put(event, chatRoomGraphQLDto));
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);
        return response;
    }

    @BatchMapping(typeName = "ChatMessageEvent", field = "chatMessage")
    public Map<ChatMessageEventGraphQLDto, ChatMessageGraphQLDto> chatMessage(
            List<ChatMessageEventGraphQLDto> events,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> messageIds = events.stream()
                .map(ChatMessageEventGraphQLDto::getChatMessageId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<Long, ChatMessageEventGraphQLDto> chatMessageEventByChatId = events.stream()
                .collect(Collectors.toMap(ChatMessageEventGraphQLDto::getChatMessageId, Function.identity()));
        Map<ChatMessageEventGraphQLDto, ChatMessageGraphQLDto> response = new HashMap<>();

        boolean hasNext;
        do {
            Window<ChatMessage> window =
                    chatMessageService.getChatMessages(messageIds, scrollable, principal, blockedUserContext);

            for (ChatMessage chatMessage : window) {
                ChatMessageGraphQLDto chatMessageGraphQLDto =
                        conversionService.convert(chatMessage, ChatMessageGraphQLDto.class);
                ChatMessageEventGraphQLDto event = chatMessageEventByChatId.get(chatMessage.getId());
                if (event != null) {
                    response.put(event, chatMessageGraphQLDto);
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }
}
