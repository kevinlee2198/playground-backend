package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.BaseballTeamMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto
        implements Converter<BaseballTeamMetadata, BaseballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BaseballParticipantMetadataGraphQLDto convert(BaseballTeamMetadata source) {
        return new BaseballParticipantMetadataGraphQLDto(source.getScore());
    }
}
