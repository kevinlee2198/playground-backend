package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.PlaygroundUserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PlaygroundUserToPlaygroundUserGraphQLDto implements Converter<PlaygroundUser, PlaygroundUserGraphQLDto> {
    @Override
    public @Nullable PlaygroundUserGraphQLDto convert(PlaygroundUser source) {
        PlaygroundUserGraphQLDto destination = new PlaygroundUserGraphQLDto();
        destination.setId(source.getId());
        destination.setFirstName(source.getFirstName());
        destination.setLastName(source.getLastName());
        return destination;
    }
}
