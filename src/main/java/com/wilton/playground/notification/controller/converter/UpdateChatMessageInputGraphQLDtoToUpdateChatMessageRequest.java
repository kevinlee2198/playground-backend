package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.UpdateChatMessageInputGraphQLDto;
import com.wilton.playground.notification.service.dto.UpdateChatMessageRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateChatMessageInputGraphQLDtoToUpdateChatMessageRequest
        implements Converter<UpdateChatMessageInputGraphQLDto, UpdateChatMessageRequest> {
    @Override
    public UpdateChatMessageRequest convert(UpdateChatMessageInputGraphQLDto source) {
        UpdateChatMessageRequest destination = null;
        if (source.textMessage() != null) {
            destination =
                    new UpdateTextChatMessageInputGraphQLDtoToUpdateChatMessageRequest().convert(source.textMessage());
        }

        return destination;
    }
}
