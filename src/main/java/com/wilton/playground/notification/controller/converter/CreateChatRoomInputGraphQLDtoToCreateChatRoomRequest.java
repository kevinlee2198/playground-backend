package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.CreateChatRoomInputGraphQLDto;
import com.wilton.playground.notification.service.dto.CreateChatRoomRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateChatRoomInputGraphQLDtoToCreateChatRoomRequest
        implements Converter<CreateChatRoomInputGraphQLDto, CreateChatRoomRequest> {
    @Override
    public @Nullable CreateChatRoomRequest convert(CreateChatRoomInputGraphQLDto source) {
        CreateChatRoomRequest destination = new CreateChatRoomRequest();
        destination.setName(source.name());
        destination.setMembers(source.userIds());
        destination.setDirectMessage(source.isDirectMessage());
        return destination;
    }
}
