package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BaseballIndividualMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BaseballIndividualMetadataToBaseballParticipantMetadataGraphQLDto
        implements Converter<BaseballIndividualMetadata, BaseballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BaseballParticipantMetadataGraphQLDto convert(BaseballIndividualMetadata source) {
        return new BaseballParticipantMetadataGraphQLDto(source.getScore());
    }
}
