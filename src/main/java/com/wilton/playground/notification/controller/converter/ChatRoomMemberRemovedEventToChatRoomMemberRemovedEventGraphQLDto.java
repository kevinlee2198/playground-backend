package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberRemovedEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberRemovedEvent;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomMemberRemovedEventToChatRoomMemberRemovedEventGraphQLDto
        implements Converter<ChatRoomMemberRemovedEvent, ChatRoomMemberRemovedEventGraphQLDto> {
    @Override
    public @Nullable ChatRoomMemberRemovedEventGraphQLDto convert(ChatRoomMemberRemovedEvent source) {
        ChatRoomMemberRemovedEventGraphQLDto destination = new ChatRoomMemberRemovedEventGraphQLDto();
        destination.setChatRoomId(source.getChatRoomId());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setUserId(source.getUserId().toString());
        return destination;
    }
}
