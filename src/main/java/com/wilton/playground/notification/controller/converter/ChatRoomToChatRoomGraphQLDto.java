package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.ChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import org.springframework.core.convert.converter.Converter;

public class ChatRoomToChatRoomGraphQLDto implements Converter<ChatRoom, ChatRoomGraphQLDto> {
    @Override
    public ChatRoomGraphQLDto convert(ChatRoom source) {
        if (source instanceof DirectMessageChatRoom directMessage) {
            return new DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto().convert(directMessage);
        } else if (source instanceof GroupChatRoom groupChat) {
            return new GroupChatRoomToGroupChatRoomGraphQLDto().convert(groupChat);
        }
        return null;
    }
}
