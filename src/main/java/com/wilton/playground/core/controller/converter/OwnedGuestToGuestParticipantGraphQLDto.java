package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GuestParticipantGraphQLDto;
import com.wilton.playground.core.service.dto.OwnedGuest;
import org.springframework.core.convert.converter.Converter;

public class OwnedGuestToGuestParticipantGraphQLDto implements Converter<OwnedGuest, GuestParticipantGraphQLDto> {

    @Override
    public GuestParticipantGraphQLDto convert(OwnedGuest source) {
        return new GuestParticipantGraphQLDto(
                source.id(), source.displayName(), source.addedByUserId(), source.gameCount());
    }
}
