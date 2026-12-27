package com.wilton.playground.core.controller.converter.sport.soccer;

import com.wilton.playground.core.controller.dto.sport.soccer.SoccerGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import org.springframework.core.convert.converter.Converter;

public class SoccerGameMetadataToSoccerGameMetadataGraphQLDto
        implements Converter<SoccerGameMetadata, SoccerGameMetadataGraphQLDto> {
    @Override
    public SoccerGameMetadataGraphQLDto convert(SoccerGameMetadata source) {
        return new SoccerGameMetadataGraphQLDto(source.getFormat(), source.getPeriods(), source.getMinutesPerPeriod());
    }
}
