package com.wilton.playground.core.controller.converter.sport.volleyball;

import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto
        implements Converter<VolleyballGameMetadata, VolleyballGameMetadataGraphQLDto> {
    @Override
    public @Nullable VolleyballGameMetadataGraphQLDto convert(VolleyballGameMetadata source) {
        return new VolleyballGameMetadataGraphQLDto(
                source.getFormat(),
                source.getBestOf(),
                source.getPointsPerSet(),
                source.getPointsPerFinalSet(),
                source.getWinByTwo());
    }
}
