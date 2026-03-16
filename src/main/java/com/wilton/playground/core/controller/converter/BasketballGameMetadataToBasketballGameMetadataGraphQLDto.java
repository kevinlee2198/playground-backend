package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballGameMetadataToBasketballGameMetadataGraphQLDto
        implements Converter<BasketballGameMetadata, BasketballGameMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballGameMetadataGraphQLDto convert(BasketballGameMetadata source) {
        return new BasketballGameMetadataGraphQLDto(source.getSubtype(), source.getPeriods());
    }
}
