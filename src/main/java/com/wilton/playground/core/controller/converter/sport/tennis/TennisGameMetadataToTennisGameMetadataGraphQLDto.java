package com.wilton.playground.core.controller.converter.sport.tennis;

import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class TennisGameMetadataToTennisGameMetadataGraphQLDto
        implements Converter<TennisGameMetadata, TennisGameMetadataGraphQLDto> {
    @Override
    public @Nullable TennisGameMetadataGraphQLDto convert(TennisGameMetadata source) {
        return new TennisGameMetadataGraphQLDto(
                source.getFormat(),
                source.getBestOf() != null ? source.getBestOf() : 0,
                source.getTiebreakFinalSet() != null ? source.getTiebreakFinalSet() : false);
    }
}
