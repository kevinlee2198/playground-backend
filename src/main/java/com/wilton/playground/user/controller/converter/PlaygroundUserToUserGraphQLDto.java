package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PlaygroundUserToUserGraphQLDto implements Converter<PlaygroundUser, UserGraphQLDto> {
    @Override
    public @Nullable UserGraphQLDto convert(PlaygroundUser source) {
        UserGraphQLDto destination = new UserGraphQLDto();
        destination.setId(source.getId());
        destination.setUsername(source.getUsername());
        destination.setFirstName(source.getFirstName());
        destination.setLastName(source.getLastName());
        destination.setDisplayName(source.getDisplayName());
        destination.setBiography(source.getBiography());
        // Populate biometrics raw. Visibility gating is applied separately (see UserController).
        destination.setBirthDate(source.getBirthDate().orElse(null));
        destination.setHeight(source.getHeight().orElse(null));
        destination.setWeight(source.getWeight().orElse(null));
        destination.setAthleticProfileVisibility(source.getAthleticProfileVisibility());
        return destination;
    }
}
