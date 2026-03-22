package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.DirectMessageChatRoomGraphQLDto;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import java.util.stream.Collectors;
import org.hibernate.Hibernate;
import org.springframework.core.convert.converter.Converter;

public class DirectMessageChatRoomToDirectMessageChatRoomGraphQLDto
        implements Converter<DirectMessageChatRoom, DirectMessageChatRoomGraphQLDto> {
    @Override
    public DirectMessageChatRoomGraphQLDto convert(DirectMessageChatRoom source) {
        DirectMessageChatRoomGraphQLDto destination = new DirectMessageChatRoomGraphQLDto();
        destination.setId(source.getId());
        destination.setCreatedDate(source.getCreatedDate());
        destination.setLastModifiedDate(source.getLastModifiedDate());
        // Only populate memberUserIds when the members collection is already initialized.
        // When it is not (detached entity), the canMessage batch mapping will fall back
        // to loading members from the repository.
        if (Hibernate.isInitialized(source.getMembers())) {
            destination.setMemberUserIds(
                    source.getMembers().stream().map(m -> m.getUser().getId()).collect(Collectors.toSet()));
        }
        return destination;
    }
}
