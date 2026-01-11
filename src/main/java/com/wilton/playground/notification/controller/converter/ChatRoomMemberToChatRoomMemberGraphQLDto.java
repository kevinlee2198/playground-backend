package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoomMember;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomMemberToChatRoomMemberGraphQLDto implements Converter<ChatRoomMember, ChatRoomMemberGraphQLDto> {
    @Override
    public @Nullable ChatRoomMemberGraphQLDto convert(ChatRoomMember source) {
        ChatRoomMemberGraphQLDto destination = new ChatRoomMemberGraphQLDto();
        destination.setId(source.getId());
        destination.setUserId(source.getUser().getId());
        destination.setRole(source.getRole());
        destination.setJoinedDate(source.getCreatedDate());
        return destination;
    }
}
