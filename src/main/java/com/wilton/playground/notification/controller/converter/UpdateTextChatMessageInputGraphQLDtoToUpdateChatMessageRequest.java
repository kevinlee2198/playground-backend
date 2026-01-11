package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.UpdateTextChatMessageInputGraphQLDto;
import com.wilton.playground.notification.service.dto.UpdateTextChatMessageRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateTextChatMessageInputGraphQLDtoToUpdateChatMessageRequest
        implements Converter<UpdateTextChatMessageInputGraphQLDto, UpdateTextChatMessageRequest> {
    @Override
    public @Nullable UpdateTextChatMessageRequest convert(UpdateTextChatMessageInputGraphQLDto source) {
        UpdateTextChatMessageRequest destination = new UpdateTextChatMessageRequest();
        destination.setId(source.id());
        destination.setMessage(source.content());
        return destination;
    }
}
