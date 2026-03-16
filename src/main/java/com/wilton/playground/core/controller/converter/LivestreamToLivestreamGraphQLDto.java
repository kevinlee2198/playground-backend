package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.domain.Livestream;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class LivestreamToLivestreamGraphQLDto implements Converter<Livestream, LivestreamGraphQLDto> {
    @Override
    public @Nullable LivestreamGraphQLDto convert(Livestream source) {
        return new LivestreamGraphQLDto(
                source.getId(),
                source.getGame().getId(),
                source.getUser().getId(),
                source.getProvider(),
                source.getTitle(),
                source.getDescription(),
                source.getStreamUrl(),
                source.getStatus());
    }
}
