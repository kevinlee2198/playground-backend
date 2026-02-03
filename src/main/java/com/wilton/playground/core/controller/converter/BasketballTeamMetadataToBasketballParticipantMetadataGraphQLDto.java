package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballTeamMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballTeamMetadataToBasketballParticipantMetadataGraphQLDto
        implements Converter<BasketballTeamMetadata, BasketballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballParticipantMetadataGraphQLDto convert(BasketballTeamMetadata source) {
        BasketballParticipantMetadataGraphQLDto destination = new BasketballParticipantMetadataGraphQLDto();
        destination.setScore(source.getScore());
        return destination;
    }
}
