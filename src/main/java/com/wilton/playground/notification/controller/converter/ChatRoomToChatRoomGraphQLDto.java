package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.CasualGroupChatRoom;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomToChatRoomGraphQLDto implements Converter<ChatRoom, ChatRoomGraphQLDto> {
    @Override
    public ChatRoomGraphQLDto convert(ChatRoom source) {
        return switch (source) {
            case DirectMessageChatRoom dm -> new DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto().convert(dm);
            case GroupChatRoom _, LeagueChatRoom _, CasualGroupChatRoom _ -> toGroupChatRoomDto(source);
            default -> null;
        };
    }

    private static GroupChatRoomGraphQLDto toGroupChatRoomDto(ChatRoom source) {
        GroupChatRoomGraphQLDto destination = new GroupChatRoomGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setLastModifiedDate(source.getLastModifiedDate());
        destination.setLastMessageDate(source.getLastMessageDate());
        return destination;
    }
}
