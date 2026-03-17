package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.PickleballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class PickleballGameMetadataToPickleballGameMetadataGraphQLDto
        implements Converter<PickleballGameMetadata, PickleballGameMetadataGraphQLDto> {
    @Override
    public @Nullable PickleballGameMetadataGraphQLDto convert(PickleballGameMetadata source) {
        return new PickleballGameMetadataGraphQLDto(
                source.getSubtype(),
                source.getBestOf(),
                source.getPointsPerGame(),
                source.getWinByTwo(),
                source.getScoringType());
    }
}
