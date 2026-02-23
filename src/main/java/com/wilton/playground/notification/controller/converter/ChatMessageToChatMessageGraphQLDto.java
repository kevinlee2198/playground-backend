package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatMessageGraphQLDto;
import com.wilton.playground.notification.domain.ChatMessage;
import com.wilton.playground.notification.domain.MediaChatMessage;
import com.wilton.playground.notification.domain.SystemChatMessage;
import com.wilton.playground.notification.domain.TextChatMessage;
import org.springframework.core.convert.converter.Converter;

public class ChatMessageToChatMessageGraphQLDto implements Converter<ChatMessage, ChatMessageGraphQLDto> {
    @Override
    public ChatMessageGraphQLDto convert(ChatMessage source) {
        if (source instanceof TextChatMessage textMessage) {
            return new TextChatMessageToTextChatMessageGraphQLDto().convert(textMessage);
        } else if (source instanceof MediaChatMessage mediaMessage) {
            return new MediaChatMessageToMediaChatMessageGraphQLDto().convert(mediaMessage);
        } else if (source instanceof SystemChatMessage systemMessage) {
            return new SystemChatMessageToSystemChatMessageGraphQLDto().convert(systemMessage);
        }
        return null;
    }
}
