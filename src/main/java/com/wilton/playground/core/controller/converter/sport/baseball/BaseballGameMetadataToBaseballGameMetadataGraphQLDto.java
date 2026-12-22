package com.wilton.playground.core.controller.converter.sport.baseball;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BaseballGameMetadata;
import org.springframework.core.convert.converter.Converter;

public class BaseballGameMetadataToBaseballGameMetadataGraphQLDto
        implements Converter<BaseballGameMetadata, BaseballGameMetadataGraphQLDto> {
    @Override
    public BaseballGameMetadataGraphQLDto convert(BaseballGameMetadata source) {
        return new BaseballGameMetadataGraphQLDto(source.getInnings());
    }
}
