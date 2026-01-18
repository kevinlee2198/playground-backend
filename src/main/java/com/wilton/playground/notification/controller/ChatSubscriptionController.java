package com.wilton.playground.notification.controller;

import com.wilton.playground.notification.controller.dto.event.ChatMessageDeletedEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageSentEventGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageUpdatedEventGraphQLDto;
import com.wilton.playground.notification.service.ChatEventPublisher;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
public class ChatSubscriptionController {

    private final ChatEventPublisher eventPublisher;
    private final ConversionService conversionService;

    @Autowired
    public ChatSubscriptionController(ChatEventPublisher eventPublisher, ConversionService conversionService) {
        this.eventPublisher = eventPublisher;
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
}
