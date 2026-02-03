package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.FootballIndividualMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class FootballIndividualMetadataToFootballParticipantMetadataGraphQLDto
        implements Converter<FootballIndividualMetadata, FootballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable FootballParticipantMetadataGraphQLDto convert(FootballIndividualMetadata source) {
        FootballParticipantMetadataGraphQLDto destination = new FootballParticipantMetadataGraphQLDto();
        destination.setScore(source.getScore());
        return destination;
    }
}
