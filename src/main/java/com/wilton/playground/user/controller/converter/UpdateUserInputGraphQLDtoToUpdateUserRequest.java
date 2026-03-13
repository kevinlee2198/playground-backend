package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UpdateUserInputGraphQLDto;
import com.wilton.playground.user.service.dto.UpdateUserRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateUserInputGraphQLDtoToUpdateUserRequest
        implements Converter<UpdateUserInputGraphQLDto, UpdateUserRequest> {
    @Override
    public @Nullable UpdateUserRequest convert(UpdateUserInputGraphQLDto source) {
        UpdateUserRequest destination = new UpdateUserRequest();
        destination.setBiography(source.biography());
        destination.setDisplayName(source.displayName());
        return destination;
    }
}
