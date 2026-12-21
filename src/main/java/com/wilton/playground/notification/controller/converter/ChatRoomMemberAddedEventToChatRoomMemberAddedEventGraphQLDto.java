package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.controller.dto.event.ChatRoomMemberAddedEventGraphQLDto;
import com.wilton.playground.notification.service.dto.event.ChatRoomMemberAddedEvent;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomMemberAddedEventToChatRoomMemberAddedEventGraphQLDto
        implements Converter<ChatRoomMemberAddedEvent, ChatRoomMemberAddedEventGraphQLDto> {
    @Override
    public @Nullable ChatRoomMemberAddedEventGraphQLDto convert(ChatRoomMemberAddedEvent source) {
        ChatRoomMemberAddedEventGraphQLDto destination = new ChatRoomMemberAddedEventGraphQLDto();
        destination.setChatRoomId(source.getChatRoomId());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setMember(new ChatRoomMemberGraphQLDto(
                source.getChatRoomMemberId(), source.getUserId(), source.getRole(), source.getJoinedDate()));
        return destination;
    }
}
