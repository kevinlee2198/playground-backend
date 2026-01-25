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
        ChatEventGraphQLDto destination = null;
        if (source instanceof ChatMessageSentEvent) {
            destination =
                    new ChatMessageSentEventToChatMessageSentEventGraphQLDto().convert((ChatMessageSentEvent) source);
        } else if (source instanceof ChatMessageUpdatedEvent) {
            destination = new ChatMessageUpdatedEventToChatMessageUpdatedEventGraphQLDto()
                    .convert((ChatMessageUpdatedEvent) source);
        } else if (source instanceof ChatMessageDeletedEvent) {
            destination = new ChatMessageDeletedEventToChatMessageDeletedEventGraphQLDto()
                    .convert((ChatMessageDeletedEvent) source);
        } else if (source instanceof ChatRoomMemberAddedEvent) {
            destination = new ChatRoomMemberAddedEventToChatRoomMemberAddedEventGraphQLDto()
                    .convert((ChatRoomMemberAddedEvent) source);
        } else if (source instanceof ChatRoomMemberRemovedEvent) {
            destination = new ChatRoomMemberRemovedEventToChatRoomMemberRemovedEventGraphQLDto()
                    .convert((ChatRoomMemberRemovedEvent) source);
        }
        return destination;
    }
}
