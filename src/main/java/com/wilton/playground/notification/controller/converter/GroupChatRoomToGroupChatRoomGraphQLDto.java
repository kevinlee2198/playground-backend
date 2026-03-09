package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.GroupChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.GroupChatRoom;
import org.springframework.core.convert.converter.Converter;

public class GroupChatRoomToGroupChatRoomGraphQLDto implements Converter<GroupChatRoom, GroupChatRoomGraphQLDto> {
    @Override
    public GroupChatRoomGraphQLDto convert(GroupChatRoom source) {
        GroupChatRoomGraphQLDto destination = new GroupChatRoomGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setLastModifiedDate(source.getLastModifiedDate());
        return destination;
    }
}
