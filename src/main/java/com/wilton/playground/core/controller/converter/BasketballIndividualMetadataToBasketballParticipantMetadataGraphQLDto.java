package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballIndividualMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballIndividualMetadataToBasketballParticipantMetadataGraphQLDto
        implements Converter<BasketballIndividualMetadata, BasketballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballParticipantMetadataGraphQLDto convert(BasketballIndividualMetadata source) {
        return new BasketballParticipantMetadataGraphQLDto(source.getScore());
    }
}
