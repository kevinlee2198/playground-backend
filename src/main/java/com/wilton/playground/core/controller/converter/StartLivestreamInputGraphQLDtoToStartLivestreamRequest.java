package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.StartLivestreamInputGraphQLDto;
import com.wilton.playground.core.service.dto.StartLivestreamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class StartLivestreamInputGraphQLDtoToStartLivestreamRequest
        implements Converter<StartLivestreamInputGraphQLDto, StartLivestreamRequest> {
    @Override
    public @Nullable StartLivestreamRequest convert(StartLivestreamInputGraphQLDto source) {
        StartLivestreamRequest destination = new StartLivestreamRequest();
        destination.setGameId(source.gameId());
        destination.setProvider(source.provider());
        destination.setTitle(source.title());
        destination.setDescription(source.description());
        destination.setStreamUrl(source.streamUrl());
        return destination;
    }
}
