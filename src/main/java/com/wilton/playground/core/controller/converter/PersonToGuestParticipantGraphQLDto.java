package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.user.domain.Person;
import org.springframework.core.convert.converter.Converter;

public class PersonToGuestParticipantGraphQLDto implements Converter<Person, GuestParticipantGraphQLDto> {

    @Override
    public GuestParticipantGraphQLDto convert(Person source) {
        return new GuestParticipantGraphQLDto(source.getId(), source.getName(), source.getAddedByUserId(), null);
    }
}
