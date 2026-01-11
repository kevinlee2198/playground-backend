package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.TextChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import com.wilton.playground.notification.service.ChatMessageService;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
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

    private Window<ChatMessageGraphQLDto> getChatRoomMessages(Long roomId, ScrollSubrange subrange, PlaygroundPrincipal principal) {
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
}
