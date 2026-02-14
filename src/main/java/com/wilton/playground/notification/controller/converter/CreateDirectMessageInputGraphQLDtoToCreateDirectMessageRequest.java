package com.wilton.playground.notification.controller.converter;

import com.wilton.playground.notification.controller.dto.CreateDirectMessageInputGraphQLDto;
import com.wilton.playground.notification.service.dto.CreateDirectMessageRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateDirectMessageInputGraphQLDtoToCreateDirectMessageRequest
        implements Converter<CreateDirectMessageInputGraphQLDto, CreateDirectMessageRequest> {
    @Override
    public @Nullable CreateDirectMessageRequest convert(CreateDirectMessageInputGraphQLDto source) {
        CreateDirectMessageRequest destination = new CreateDirectMessageRequest();
        destination.setUserId(source.userId());
        return destination;
    }
}
