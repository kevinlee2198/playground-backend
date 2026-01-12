package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.LivestreamGraphQLDto;
import com.wilton.playground.core.domain.Livestream;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class LivestreamToLivestreamGraphQLDto implements Converter<Livestream, LivestreamGraphQLDto> {
    @Override
    public @Nullable LivestreamGraphQLDto convert(Livestream source) {
        LivestreamGraphQLDto destination = new LivestreamGraphQLDto();
        destination.setId(source.getId());
        destination.setUserId(source.getUser().getId());
        destination.setGameId(source.getGame().getId());
        destination.setProvider(source.getProvider());
        destination.setStatus(source.getStatus());
        destination.setTitle(source.getTitle());
        destination.setDescription(source.getDescription());
        destination.setStreamUrl(source.getStreamUrl());
        return destination;
    }
}
