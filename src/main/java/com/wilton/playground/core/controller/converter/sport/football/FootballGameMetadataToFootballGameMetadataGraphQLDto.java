package com.wilton.playground.core.controller.converter.sport.football;

import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class FootballGameMetadataToFootballGameMetadataGraphQLDto
        implements Converter<FootballGameMetadata, FootballGameMetadataGraphQLDto> {
    @Override
    public @Nullable FootballGameMetadataGraphQLDto convert(FootballGameMetadata source) {
        return new FootballGameMetadataGraphQLDto(source.getFormat(), source.getPeriods());
    }
}
