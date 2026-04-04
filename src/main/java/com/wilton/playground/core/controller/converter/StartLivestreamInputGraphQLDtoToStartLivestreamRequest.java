package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.StartLivestreamInputGraphQLDto;
import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class StartLivestreamInputGraphQLDtoToStartLivestreamRequest
        implements Converter<StartLivestreamInputGraphQLDto, StartLivestreamRequest> {
    @Override
    public @Nullable StartLivestreamRequest convert(StartLivestreamInputGraphQLDto source) {
        MediaSource mediaSource =
                switch (source.source()) {
                    case YOUTUBE -> MediaSource.YOUTUBE;
                    case TWITCH -> MediaSource.TWITCH;
                };
        return new StartLivestreamRequest(
                source.gameId(), mediaSource, source.title(), source.description(), source.url(), source.embedUrl());
    }
}
