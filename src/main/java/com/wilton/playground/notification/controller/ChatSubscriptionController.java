package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageDeletedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageSentEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageUpdatedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberAddedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberRemovedEventGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.ChatRoomMember;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.ChatRoomService;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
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
import org.springframework.graphql.data.method.annotation.Argument;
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
    public Flux<ChatMessageSentEventGraphQLDto> chatMessageSent(
            @Argument Long chatRoomId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(chatRoomId)
                .ofType(ChatMessageEvent.class)
                .filter(event -> event instanceof ChatMessageSentEvent)
                // todo - add filter for if user is part of chat room
                .map(event -> conversionService.convert(event, ChatMessageSentEventGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatMessageUpdatedEventGraphQLDto> chatMessageUpdated(
            @Argument Long chatRoomId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(chatRoomId)
                .ofType(ChatMessageEvent.class)
                .filter(event -> event instanceof ChatMessageUpdatedEvent)
                .map(event -> conversionService.convert(event, ChatMessageUpdatedEventGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatMessageDeletedEventGraphQLDto> chatMessageDeleted(
            @Argument Long chatRoomId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(chatRoomId)
                .ofType(ChatMessageEvent.class)
                .filter(event -> event instanceof ChatMessageDeletedEvent)
                .map(event -> conversionService.convert(event, ChatMessageDeletedEventGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatRoomMemberAddedEventGraphQLDto> chatRoomMemberAdded(
            @Argument Long chatRoomId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(chatRoomId)
                .ofType(ChatMessageEvent.class)
                .filter(event -> event instanceof ChatRoomMemberAddedEvent)
                .map(event -> conversionService.convert(event, ChatRoomMemberAddedEventGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @SubscriptionMapping
    public Flux<ChatRoomMemberRemovedEventGraphQLDto> chatRoomMemberRemoved(
            @Argument Long chatRoomId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return eventPublisher
                .events(chatRoomId)
                .ofType(ChatMessageEvent.class)
                .filter(event -> event instanceof ChatRoomMemberRemovedEvent)
                .map(event -> conversionService.convert(event, ChatRoomMemberRemovedEventGraphQLDto.class));
    }

    @BatchMapping(typeName = "ChatEvent")
    public Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> chatRoom(
            List<ChatEventGraphQLDto> chatEvents, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> roomIds = chatEvents.stream()
                .map(ChatEventGraphQLDto::getChatRoomId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ChatRoom> chatRooms = chatRoomService.getChatRooms(roomIds, principal).stream()
                .collect(Collectors.toMap(ChatRoom::getId, Function.identity()));

        Map<ChatEventGraphQLDto, ChatRoomGraphQLDto> response = new HashMap<>();
        for (ChatEventGraphQLDto dto : chatEvents) {
            ChatRoom chatRoom = chatRooms.get(dto.getChatRoomId());
            response.put(dto, conversionService.convert(chatRoom, ChatRoomGraphQLDto.class));
        }
        return response;
    }

    @BatchMapping(typeName = "ChatMessageEvent")
    public Map<ChatMessageEventGraphQLDto, ChatMessageGraphQLDto> chatMessage(
            List<ChatMessageEventGraphQLDto> events, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> replyToIds = events.stream()
                .map(ChatMessageEventGraphQLDto::getChatMessageId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ChatMessage> chatMessages = chatMessageService.getChatMessages(replyToIds, principal).stream()
                .collect(Collectors.toMap(ChatMessage::getId, Function.identity()));

        Map<ChatMessageEventGraphQLDto, ChatMessageGraphQLDto> response = new HashMap<>();
        for (ChatMessageEventGraphQLDto event : events) {
            ChatMessage replyChatMessage = chatMessages.get(event.getChatMessageId());
            response.put(event, conversionService.convert(replyChatMessage, ChatMessageGraphQLDto.class));
        }
        return response;
    }

    @BatchMapping(typeName = "ChatRoomMemberAddedEvent")
    public Map<ChatRoomMemberAddedEventGraphQLDto, ChatRoomMemberGraphQLDto> member(
            List<ChatRoomMemberAddedEventGraphQLDto> chatEvents, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> chatRoomMemberIds = chatEvents.stream()
                .map(ChatRoomMemberAddedEventGraphQLDto::getChatRoomMemberId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();
        Map<Long, ChatRoomMember> chatRoomMemberMap = new HashMap<>();

        boolean hasNext;
        do {
            Window<ChatRoomMember> chatRoomMembers = chatRoomService.getChatRoomMembers(
                    chatRoomMemberIds, new Scrollable(position, limit, sort), principal);
            hasNext = chatRoomMembers.hasNext();
            if (hasNext) {
                position = chatRoomMembers.positionAt(chatRoomMembers.size() - 1);
            }
            chatRoomMembers.stream().forEach(member -> chatRoomMemberMap.put(member.getId(), member));
        } while (hasNext);

        Map<ChatRoomMemberAddedEventGraphQLDto, ChatRoomMemberGraphQLDto> response = new HashMap<>();
        for (ChatRoomMemberAddedEventGraphQLDto dto : chatEvents) {
            ChatRoomMember chatRoomMember = chatRoomMemberMap.get(dto.getChatRoomMemberId());
            response.put(dto, conversionService.convert(chatRoomMember, ChatRoomMemberGraphQLDto.class));
        }
        return response;
    }
}
