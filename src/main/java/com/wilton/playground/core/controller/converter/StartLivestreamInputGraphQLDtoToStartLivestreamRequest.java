package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.core.controller.dto.StartLivestreamInputGraphQLDto;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class StartLivestreamInputGraphQLDtoToStartLivestreamRequest
        implements Converter<StartLivestreamInputGraphQLDto, StartLivestreamRequest> {
    @Override
    public @Nullable StartLivestreamRequest convert(StartLivestreamInputGraphQLDto source) {
        MediaSource mediaSource =
                switch (source.provider()) {
                    case YOUTUBE -> MediaSource.YOUTUBE;
                    case TWITCH -> MediaSource.TWITCH;
                };
        String url = source.streamUrl() != null ? source.streamUrl().toString() : null;
        return new StartLivestreamRequest(
                source.gameId(), mediaSource, source.title(), source.description(), url, null);
    }
}
