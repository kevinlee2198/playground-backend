package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.domain.GuestParticipant;
import org.springframework.core.convert.converter.Converter;

public class GuestParticipantToGuestParticipantGraphQLDto
        implements Converter<GuestParticipant, GuestParticipantGraphQLDto> {

    @Override
    public GuestParticipantGraphQLDto convert(GuestParticipant source) {
        return new GuestParticipantGraphQLDto(source.getId(), source.getDisplayName(), source.getAddedByUserId(), null);
    }
}
