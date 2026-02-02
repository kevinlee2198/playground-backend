package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.FootballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.FootballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class FootballGameMetadataToFootballGameMetadataGraphQLDto
        implements Converter<FootballGameMetadata, FootballGameMetadataGraphQLDto> {
    @Override
    public @Nullable FootballGameMetadataGraphQLDto convert(FootballGameMetadata source) {
        FootballGameMetadataGraphQLDto destination = new FootballGameMetadataGraphQLDto();
        destination.setSubtype(source.getSubtype());
        destination.setPeriods(source.getPeriods() != null ? source.getPeriods() : 0);
        return destination;
    }
}
