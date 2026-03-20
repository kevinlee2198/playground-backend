package com.wilton.playground.core.controller.converter.sport.basketball;

import com.wilton.playground.core.controller.dto.sport.basketball.BasketballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BasketballTeamMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballTeamMetadataToBasketballParticipantMetadataGraphQLDto
        implements Converter<BasketballTeamMetadata, BasketballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballParticipantMetadataGraphQLDto convert(BasketballTeamMetadata source) {
        return new BasketballParticipantMetadataGraphQLDto(source.getScore());
    }
}
