package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.DeleteChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.DeleteChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendTextChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendTextChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateTextChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateTextChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatMessageEventGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendTextChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatMessageController {
    private final ChatMessageService chatMessageService;
    private final ConversionService conversionService;

    @Autowired
    public ChatMessageController(ChatMessageService chatMessageService, ConversionService conversionService) {
        this.chatMessageService = chatMessageService;
        this.conversionService = conversionService;
    }

    @SchemaMapping(typeName = "ChatRoom", field = "chatMessages")
    public Window<ChatMessageGraphQLDto> chatMessages(
            ChatRoomGraphQLDto chatRoom,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return getChatRoomMessages(chatRoom.getId(), subrange, principal);
    }

    private Window<ChatMessageGraphQLDto> getChatRoomMessages(
            Long roomId, ScrollSubrange subrange, PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);

        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Sort sort = Sort.by("createdDate").ascending().and(Sort.by("id").ascending());

        Window<ChatMessage> messages =
                chatMessageService.getMessages(roomId, new Scrollable(position, limit, sort), principal);
        return messages.map(message -> {
            if (message instanceof TextChatMessage) {
                return conversionService.convert(message, TextChatMessageGraphQLDto.class);
            }
            return null;
        });
    }

    @BatchMapping(typeName = "ChatMessage")
    public Map<ChatMessageGraphQLDto, ChatMessageGraphQLDto> replyTo(
            List<ChatMessageGraphQLDto> chatMessages, @ContextValue PlaygroundPrincipal principal) {
        Set<Long> replyToIds = chatMessages.stream()
                .map(ChatMessageGraphQLDto::getReplyToId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ChatMessage> replyChatMessages = chatMessageService.getChatMessages(replyToIds, principal).stream()
                .collect(Collectors.toMap(ChatMessage::getId, Function.identity()));

        Map<ChatMessageGraphQLDto, ChatMessageGraphQLDto> response = new HashMap<>();
        for (ChatMessageGraphQLDto dto : chatMessages) {
            if (dto.getReplyToId() == null) {
                response.put(dto, null);
                continue;
            }

            ChatMessage replyChatMessage = replyChatMessages.get(dto.getReplyToId());
            if (replyChatMessage == null) {
                response.put(dto, null);
            } else {
                response.put(dto, conversionService.convert(replyChatMessage, ChatMessageGraphQLDto.class));
            }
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

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public SendTextChatMessageResponseGraphQLDto sendTextChatMessage(
            @Argument SendTextChatMessageInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatMessage chatMessage = chatMessageService.sendChatMessage(
                conversionService.convert(input, SendTextChatMessageRequest.class), principal);
        SendTextChatMessageResponseGraphQLDto response = new SendTextChatMessageResponseGraphQLDto();
        response.setChatMessage(conversionService.convert(chatMessage, TextChatMessageGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdateTextChatMessageResponseGraphQLDto updateTextChatMessage(
            @Argument UpdateTextChatMessageInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ChatMessage chatMessage = chatMessageService.updateChatMessage(
                conversionService.convert(input, UpdateTextChatMessageRequest.class), principal);
        UpdateTextChatMessageResponseGraphQLDto response = new UpdateTextChatMessageResponseGraphQLDto();
        response.setMessage(conversionService.convert(chatMessage, TextChatMessageGraphQLDto.class));
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public DeleteChatMessageResponseGraphQLDto deleteChatMessage(
            @Argument DeleteChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Optional<ChatMessage> chatMessage = chatMessageService.deleteMessage(input.id(), principal);
        DeleteChatMessageResponseGraphQLDto response = new DeleteChatMessageResponseGraphQLDto();
        response.setId(input.id());
        return response;
    }
}
