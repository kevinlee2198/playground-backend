package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.StandingRsvpGraphQLDto;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class StandingRsvpToStandingRsvpGraphQLDto implements Converter<StandingRsvp, StandingRsvpGraphQLDto> {

    @Override
    public @Nullable StandingRsvpGraphQLDto convert(StandingRsvp source) {
        return new StandingRsvpGraphQLDto(
                source.getId(),
                source.getSeriesId(),
                source.getUserId(),
                source.getDefaultStatus(),
                source.getStartsFromDate());
    }
}
