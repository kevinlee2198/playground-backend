package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import org.springframework.core.convert.converter.Converter;

public class ChatMessageToChatMessageGraphQLDto implements Converter<ChatMessage, ChatMessageGraphQLDto> {
    @Override
    public ChatMessageGraphQLDto convert(ChatMessage source) {
        ChatMessageGraphQLDto destination = null;
        if (source instanceof TextChatMessage) {
            destination = new TextChatMessageToTextChatMessageGraphQLDto().convert((TextChatMessage) source);
        }
        return destination;
    }
}
