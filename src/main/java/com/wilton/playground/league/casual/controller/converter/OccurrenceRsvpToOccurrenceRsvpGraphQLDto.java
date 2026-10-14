package com.wilton.playground.league.casual.controller.converter;

import com.wilton.playground.league.casual.controller.dto.OccurrenceRsvpGraphQLDto;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class OccurrenceRsvpToOccurrenceRsvpGraphQLDto implements Converter<OccurrenceRsvp, OccurrenceRsvpGraphQLDto> {

    @Override
    public @Nullable OccurrenceRsvpGraphQLDto convert(OccurrenceRsvp source) {
        return new OccurrenceRsvpGraphQLDto(
                source.getId(),
                source.getSeriesId(),
                source.getLocalOccurrenceDate(),
                source.getUserId(),
                source.getStatus(),
                source.getSource(),
                source.getGuestName(),
                source.getWaitlistedAt(),
                source.getCreatedAt());
    }
}
