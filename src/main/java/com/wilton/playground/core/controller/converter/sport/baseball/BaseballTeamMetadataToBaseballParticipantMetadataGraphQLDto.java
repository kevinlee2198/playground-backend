package com.wilton.playground.core.controller.converter.sport.baseball;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto
        implements Converter<BaseballTeamMetadata, BaseballParticipantMetadataGraphQLDto> {
    @Override
    public @Nullable BaseballParticipantMetadataGraphQLDto convert(BaseballTeamMetadata source) {
        return new BaseballParticipantMetadataGraphQLDto(source.getScore());
    }
}
