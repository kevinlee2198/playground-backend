package com.wilton.playground.user.controller.converter;

import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.Age;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.core.convert.converter.Converter;

public class PlaygroundUserToUserGraphQLDto implements Converter<PlaygroundUser, UserGraphQLDto> {
    @Override
    public UserGraphQLDto convert(PlaygroundUser source) {
        UserGraphQLDto destination = new UserGraphQLDto();
        destination.setId(source.getId());
        destination.setUsername(source.getUsername());
        destination.setFirstName(source.getFirstName());
        destination.setLastName(source.getLastName());
        destination.setDisplayName(source.getDisplayName());
        destination.setBiography(source.getBiography());
        destination.setAge(Age.inYears(source.getBirthDate(), LocalDate.now(ZoneOffset.UTC)));
        destination.setHeight(source.getHeight());
        destination.setWeight(source.getWeight());
        destination.setAthleticProfileVisibility(source.getAthleticProfileVisibility());
        return destination;
    }
}
