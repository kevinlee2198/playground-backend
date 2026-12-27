package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.CreateGroupChatInputGraphQLDto;
import com.wilton.playground.notification.service.dto.CreateGroupChatRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateGroupChatInputGraphQLDtoToCreateGroupChatRequest
        implements Converter<CreateGroupChatInputGraphQLDto, CreateGroupChatRequest> {
    @Override
    public CreateGroupChatRequest convert(CreateGroupChatInputGraphQLDto source) {
        CreateGroupChatRequest destination = new CreateGroupChatRequest();
        destination.setRequestId(source.requestId());
        destination.setName(source.name());
        destination.setMembers(source.userIds());
        return destination;
    }
}
