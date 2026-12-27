package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoomMember;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomMemberToChatRoomMemberGraphQLDto implements Converter<ChatRoomMember, ChatRoomMemberGraphQLDto> {
    @Override
    public ChatRoomMemberGraphQLDto convert(ChatRoomMember source) {
        return new ChatRoomMemberGraphQLDto(
                source.getId(),
                source.getChatRoom().getId(),
                source.getUser().getId(),
                source.getRole(),
                source.getCreatedDate());
    }
}
