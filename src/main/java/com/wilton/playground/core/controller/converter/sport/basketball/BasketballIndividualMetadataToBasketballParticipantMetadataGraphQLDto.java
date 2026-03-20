package com.wilton.playground.core.controller.converter.sport.basketball;

import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BasketballIndividualMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballIndividualMetadataToBasketballParticipantMetadataGraphQLDto
        implements Converter<BasketballIndividualMetadata, BasketballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballParticipantMetadataGraphQLDto convert(BasketballIndividualMetadata source) {
        return new BasketballParticipantMetadataGraphQLDto(source.getScore());
    }
}
