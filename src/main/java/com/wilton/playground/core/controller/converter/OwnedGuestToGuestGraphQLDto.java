package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.GuestGraphQLDto;
import com.wilton.playground.core.service.dto.OwnedGuest;
import org.springframework.core.convert.converter.Converter;

public class OwnedGuestToGuestGraphQLDto implements Converter<OwnedGuest, GuestGraphQLDto> {

    @Override
    public GuestGraphQLDto convert(OwnedGuest source) {
        return new GuestGraphQLDto(source.id(), source.displayName(), source.gameCount());
    }
}
