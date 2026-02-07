package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomToChatRoomGraphQLDto implements Converter<ChatRoom, ChatRoomGraphQLDto> {
    @Override
    public @Nullable ChatRoomGraphQLDto convert(ChatRoom source) {
        ChatRoomGraphQLDto destination = new ChatRoomGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setDirectMessage(source.isDirectMessage());
        return destination;
    }
}
