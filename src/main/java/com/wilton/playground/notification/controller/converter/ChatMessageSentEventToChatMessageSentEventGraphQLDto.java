package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.event.ChatMessageSentEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatMessageSentEventToChatMessageSentEventGraphQLDto
        implements Converter<ChatMessageSentEvent, ChatMessageSentEventGraphQLDto> {
    @Override
    public @Nullable ChatMessageSentEventGraphQLDto convert(ChatMessageSentEvent source) {
        ChatMessageSentEventGraphQLDto destination = new ChatMessageSentEventGraphQLDto();
        destination.setChatMessageId(source.getChatMessageId());
        destination.setChatRoomId(source.getChatRoomId());
        destination.setCreatedDate(source.getCreatedDate());
        return destination;
    }
}
