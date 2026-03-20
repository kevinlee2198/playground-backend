package com.wilton.playground.core.controller.converter.sport.basketball;

import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballGameMetadataToBasketballGameMetadataGraphQLDto
        implements Converter<BasketballGameMetadata, BasketballGameMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballGameMetadataGraphQLDto convert(BasketballGameMetadata source) {
        return new BasketballGameMetadataGraphQLDto(source.getFormat(), source.getPeriods());
    }
}
