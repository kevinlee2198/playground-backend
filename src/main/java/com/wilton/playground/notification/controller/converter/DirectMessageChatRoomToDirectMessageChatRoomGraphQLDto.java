package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import java.util.stream.Collectors;
import org.springframework.core.convert.converter.Converter;

public class DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto
        implements Converter<DirectMessageChatRoom, DirectMessageChatRoomGraphQLDto> {
    @Override
    public DirectMessageChatRoomGraphQLDto convert(DirectMessageChatRoom source) {
        DirectMessageChatRoomGraphQLDto destination = new DirectMessageChatRoomGraphQLDto();
        destination.setId(source.getId());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setLastModifiedDate(source.getLastModifiedDate());
        destination.setMemberUserIds(
                source.getMembers().stream().map(m -> m.getUser().getId()).collect(Collectors.toSet()));
        return destination;
    }
}
