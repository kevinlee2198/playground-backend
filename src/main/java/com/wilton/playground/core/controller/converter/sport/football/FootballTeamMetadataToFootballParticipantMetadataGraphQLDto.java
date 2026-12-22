package com.wilton.playground.core.controller.converter.sport.football;

import com.wilton.playground.core.controller.dto.sport.football.FootballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.FootballTeamMetadata;
import org.springframework.core.convert.converter.Converter;

public class FootballTeamMetadataToFootballParticipantMetadataGraphQLDto
        implements Converter<FootballTeamMetadata, FootballParticipantMetadataGraphQLDto> {
    @Override
    public FootballParticipantMetadataGraphQLDto convert(FootballTeamMetadata source) {
        return new FootballParticipantMetadataGraphQLDto(source.getScore());
    }
}
