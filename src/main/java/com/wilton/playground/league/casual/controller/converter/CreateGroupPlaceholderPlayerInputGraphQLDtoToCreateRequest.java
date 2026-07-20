package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.CreateGroupPlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.casual.service.dto.CreateGroupPlaceholderPlayerRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateGroupPlaceholderPlayerInputGraphQLDtoToCreateRequest
        implements Converter<CreateGroupPlaceholderPlayerInputGraphQLDto, CreateGroupPlaceholderPlayerRequest> {

    @Override
    public @Nullable CreateGroupPlaceholderPlayerRequest convert(CreateGroupPlaceholderPlayerInputGraphQLDto source) {
        return new CreateGroupPlaceholderPlayerRequest(source.groupId(), source.displayName());
    }
}
