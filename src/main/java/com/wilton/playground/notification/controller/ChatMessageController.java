package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.ChatMessageNotFoundError;
import com.wilton.playground.common.controller.dto.error.ChatRoomNotFoundError;
import com.wilton.playground.common.controller.dto.error.MessageNotEditableError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.DeleteChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.DeleteChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.MediaChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.SendChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatMessageInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.UpdateChatMessageResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.UserChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.exception.MessageNotEditableException;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.notification.service.dto.SendChatMessageRequest;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
        return messages.map(message -> conversionService.convert(message, ChatMessageGraphQLDto.class));
    }

    @BatchMapping(typeName = "TextChatMessage", field = "replyTo")
    public Map<TextChatMessageGraphQLDto, UserChatMessageGraphQLDto> textReplyTo(
            List<TextChatMessageGraphQLDto> chatMessages,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return resolveReplyTo(chatMessages, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "MediaChatMessage", field = "replyTo")
    public Map<MediaChatMessageGraphQLDto, UserChatMessageGraphQLDto> mediaReplyTo(
            List<MediaChatMessageGraphQLDto> chatMessages,
            @ContextValue PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return resolveReplyTo(chatMessages, principal, blockedUserContext);
    }

    private <T extends UserChatMessageGraphQLDto> Map<T, UserChatMessageGraphQLDto> resolveReplyTo(
            List<T> chatMessages, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        Set<Long> replyToIds = chatMessages.stream()
                .map(UserChatMessageGraphQLDto::getReplyToId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        // The key is the child msg, the value is the parent
        Map<T, UserChatMessageGraphQLDto> response = new HashMap<>();
        Map<Long, List<T>> chatMessageByReplyToId = new HashMap<>();
        for (T chatMessageGraphQLDto : chatMessages) {
            if (chatMessageGraphQLDto.getReplyToId() != null) {
                chatMessageByReplyToId
                        .computeIfAbsent(chatMessageGraphQLDto.getReplyToId(), chatRoomId -> new ArrayList<>())
                        .add(chatMessageGraphQLDto);
            }
        }

        boolean hasNext;
        do {
            Window<ChatMessage> window = chatMessageService.getChatMessages(
                    replyToIds, new Scrollable(position, limit, sort), principal, blockedUserContext);

            for (ChatMessage replyChatMessage : window) {
                ChatMessageGraphQLDto converted =
                        conversionService.convert(replyChatMessage, ChatMessageGraphQLDto.class);
                if (converted instanceof UserChatMessageGraphQLDto parentMessage) {
                    List<T> children = chatMessageByReplyToId.get(replyChatMessage.getId());
                    if (children != null) {
                        children.forEach(child -> response.put(child, parentMessage));
                    }
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);
        return response;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendChatMessage(
            @Argument SendChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatMessage chatMessage = chatMessageService.sendChatMessage(
                    conversionService.convert(input, SendChatMessageRequest.class), principal);
            SendChatMessageResponseGraphQLDto response = new SendChatMessageResponseGraphQLDto();
            response.setChatMessage(conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            return new ChatRoomNotFoundError(e.getMessage(), (Long) e.getFieldValue());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateChatMessage(
            @Argument UpdateChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            ChatMessage chatMessage = chatMessageService.updateChatMessage(
                    conversionService.convert(input, UpdateChatMessageRequest.class), principal);
            UpdateChatMessageResponseGraphQLDto response = new UpdateChatMessageResponseGraphQLDto();
            response.setChatMessage(conversionService.convert(chatMessage, ChatMessageGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            return new ChatMessageNotFoundError(e.getMessage());
        } catch (MessageNotEditableException e) {
            return new MessageNotEditableError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteChatMessage(
            @Argument DeleteChatMessageInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Optional<ChatMessage> chatMessage = chatMessageService.deleteMessage(input.id(), principal);
            DeleteChatMessageResponseGraphQLDto response = new DeleteChatMessageResponseGraphQLDto();
            response.setId(input.id());
            return response;
        } catch (ResourceNotFoundException e) {
            return new ChatMessageNotFoundError(e.getMessage());
        }
    }
}
