package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.event.ChatEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.AbstractChatEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageDeletedEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageSentEvent;
import com.wilton.playground.notification.service.dto.event.ChatMessageUpdatedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import org.springframework.core.convert.converter.Converter;

public class AbstractChatEventToChatEventGraphQLDto implements Converter<AbstractChatEvent, ChatEventGraphQLDto> {
    @Override
    public ChatEventGraphQLDto convert(AbstractChatEvent source) {
        return switch (source) {
            case ChatMessageSentEvent e -> new ChatMessageSentEventToChatMessageSentEventGraphQLDto().convert(e);
            case ChatMessageUpdatedEvent e ->
                new ChatMessageUpdatedEventToChatMessageUpdatedEventGraphQLDto().convert(e);
            case ChatMessageDeletedEvent e ->
                new ChatMessageDeletedEventToChatMessageDeletedEventGraphQLDto().convert(e);
            case ChatRoomMemberAddedEvent e ->
                new ChatRoomMemberAddedEventToChatRoomMemberAddedEventGraphQLDto().convert(e);
            case ChatRoomMemberRemovedEvent e ->
                new ChatRoomMemberRemovedEventToChatRoomMemberRemovedEventGraphQLDto().convert(e);
        };
    }
}
