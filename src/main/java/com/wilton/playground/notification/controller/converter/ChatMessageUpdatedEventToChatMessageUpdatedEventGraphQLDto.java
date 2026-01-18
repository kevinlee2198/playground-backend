package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.event.ChatMessageUpdatedEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatMessageUpdatedEventToChatMessageUpdatedEventGraphQLDto
        implements Converter<ChatMessageUpdatedEvent, ChatMessageUpdatedEventGraphQLDto> {
    @Override
    public @Nullable ChatMessageUpdatedEventGraphQLDto convert(ChatMessageUpdatedEvent source) {
        ChatMessageUpdatedEventGraphQLDto destination = new ChatMessageUpdatedEventGraphQLDto();
        destination.setChatMessageId(source.getChatMessageId());
        destination.setChatRoomId(source.getChatRoomId());
        destination.setCreatedDate(source.getCreatedDate());
        return destination;
    }
}
