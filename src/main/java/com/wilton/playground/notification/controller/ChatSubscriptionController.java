package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberAddedEventGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatMessageEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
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
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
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
                .ofType(ChatMessageEvent.class)
                .map(event -> conversionService.convert(event, ChatEventGraphQLDto.class));
    }

    @BatchMapping(typeName = "ChatEvent", field = "chatRoom")
    public Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> chatRoom(
            List<ChatEventGraphQLDto> chatEvents, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> roomIds = chatEvents.stream()
                .map(ChatEventGraphQLDto::getChatRoomId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> response = new HashMap<>();
        Map<Long, List<ChatEventGraphQLDto>> chatRoomIdToChatEvents = new HashMap<>();
        for (ChatEventGraphQLDto chatEvent : chatEvents) {
            chatRoomIdToChatEvents
                    .computeIfAbsent(chatEvent.getChatRoomId(), chatRoomId -> new ArrayList<>())
                    .add(chatEvent);
        }

        boolean hasNext;
        do {
            Window<ChatRoom> window =
                    chatRoomService.getChatRooms(roomIds, new Scrollable(position, limit, sort), principal);
            for (ChatRoom chatRoom : window) {
                ChatRoomGraphQLDto chatRoomGraphQLDto = conversionService.convert(chatRoom, ChatRoomGraphQLDto.class);
                List<ChatEventGraphQLDto> events = chatRoomIdToChatEvents.get(chatRoom.getId());
                if (events != null) {
                    events.forEach(chatEvent -> response.put(chatEvent, chatRoomGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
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

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<Long, ChatMessageEventGraphQLDto> chatMessageEventByChatId = events.stream()
                .collect(Collectors.toMap(ChatMessageEventGraphQLDto::getChatMessageId, Function.identity()));
        Map<ChatMessageEventGraphQLDto, ChatMessageGraphQLDto> response = new HashMap<>();

        boolean hasNext;
        do {
            Window<ChatMessage> window = chatMessageService.getChatMessages(
                    messageIds, new Scrollable(position, limit, sort), principal, blockedUserContext);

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
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "ChatRoomMemberAddedEvent", field = "member")
    public Map<ChatRoomMemberAddedEventGraphQLDto, ChatRoomMemberGraphQLDto> member(
            List<ChatRoomMemberAddedEventGraphQLDto> chatEvents, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> chatRoomMemberIds = chatEvents.stream()
                .map(ChatRoomMemberAddedEventGraphQLDto::getChatRoomMemberId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<ChatRoomMemberAddedEventGraphQLDto, ChatRoomMemberGraphQLDto> response = new HashMap<>();
        Map<Long, ChatRoomMemberAddedEventGraphQLDto> eventByChatRoomMemberId = chatEvents.stream()
                .collect(
                        Collectors.toMap(ChatRoomMemberAddedEventGraphQLDto::getChatRoomMemberId, Function.identity()));

        boolean hasNext;
        do {
            Window<ChatRoomMember> window = chatRoomService.getChatRoomMembers(
                    chatRoomMemberIds, new Scrollable(position, limit, sort), principal);

            for (ChatRoomMember chatRoomMember : window) {
                ChatRoomMemberAddedEventGraphQLDto event = eventByChatRoomMemberId.get(chatRoomMember.getId());
                if (event != null) {
                    response.put(event, conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);
        return response;
    }
}
