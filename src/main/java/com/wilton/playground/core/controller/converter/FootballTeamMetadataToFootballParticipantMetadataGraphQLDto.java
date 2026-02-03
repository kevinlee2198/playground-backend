package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.FootballTeamMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class FootballTeamMetadataToFootballParticipantMetadataGraphQLDto
        implements Converter<FootballTeamMetadata, FootballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable FootballParticipantMetadataGraphQLDto convert(FootballTeamMetadata source) {
        FootballParticipantMetadataGraphQLDto destination = new FootballParticipantMetadataGraphQLDto();
        destination.setScore(source.getScore());
        return destination;
    }
}
