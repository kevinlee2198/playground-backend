package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.event.ChatMessageDeletedEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatMessageDeletedEventToChatMessageDeletedEventGraphQLDto
        implements Converter<ChatMessageDeletedEvent, ChatMessageDeletedEventGraphQLDto> {
    @Override
    public @Nullable ChatMessageDeletedEventGraphQLDto convert(ChatMessageDeletedEvent source) {
        ChatMessageDeletedEventGraphQLDto destination = new ChatMessageDeletedEventGraphQLDto();
        destination.setChatMessageId(source.getChatMessageId());
        destination.setChatRoomId(source.getChatRoomId());
        destination.setCreatedDate(source.getCreatedDate());
        return destination;
    }
}
