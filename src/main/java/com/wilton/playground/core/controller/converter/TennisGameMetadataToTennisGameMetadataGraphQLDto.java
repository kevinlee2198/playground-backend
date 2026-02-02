package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.TennisGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.TennisGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class TennisGameMetadataToTennisGameMetadataGraphQLDto
        implements Converter<TennisGameMetadata, TennisGameMetadataGraphQLDto> {
    @Override
    public @Nullable TennisGameMetadataGraphQLDto convert(TennisGameMetadata source) {
        TennisGameMetadataGraphQLDto destination = new TennisGameMetadataGraphQLDto();
        destination.setSubtype(source.getSubtype());
        destination.setBestOf(source.getBestOf() != null ? source.getBestOf() : 0);
        destination.setTiebreakFinalSet(source.getTiebreakFinalSet() != null ? source.getTiebreakFinalSet() : false);
        return destination;
    }
}
