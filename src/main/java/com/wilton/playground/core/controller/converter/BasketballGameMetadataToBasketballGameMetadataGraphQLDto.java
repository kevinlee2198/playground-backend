package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.sport.BasketballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.BasketballGameMetadata;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class BasketballGameMetadataToBasketballGameMetadataGraphQLDto
        implements Converter<BasketballGameMetadata, BasketballGameMetadataGraphQLDto> {
    @Override
    public @Nullable BasketballGameMetadataGraphQLDto convert(BasketballGameMetadata source) {
        BasketballGameMetadataGraphQLDto destination = new BasketballGameMetadataGraphQLDto();
        destination.setSubtype(source.getSubtype());
        destination.setPeriods(source.getPeriods() != null ? source.getPeriods() : 0);
        return destination;
    }
}
