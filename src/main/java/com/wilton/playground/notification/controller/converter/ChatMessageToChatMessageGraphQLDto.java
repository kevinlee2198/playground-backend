package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import org.hibernate.Hibernate;
import org.springframework.core.convert.converter.Converter;

public class ChatMessageToChatMessageGraphQLDto implements Converter<ChatMessage, ChatMessageGraphQLDto> {
    @Override
    public ChatMessageGraphQLDto convert(ChatMessage source) {
        return switch (Hibernate.unproxy(source, ChatMessage.class)) {
            case TextChatMessage msg -> new TextChatMessageToTextChatMessageGraphQLDto().convert(msg);
            case MediaChatMessage msg -> new MediaChatMessageToMediaChatMessageGraphQLDto().convert(msg);
            case SystemChatMessage msg -> new SystemChatMessageToSystemChatMessageGraphQLDto().convert(msg);
            default -> null;
        };
    }
}
