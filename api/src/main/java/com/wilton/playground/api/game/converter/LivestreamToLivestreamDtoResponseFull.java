package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.LivestreamDto;
import com.wilton.playground.game.domain.Livestream;
import org.springframework.core.convert.converter.Converter;

import java.net.URI;

public class LivestreamToLivestreamDtoResponseFull implements Converter<Livestream, LivestreamDto.Response.Full> {
    @Override
    public LivestreamDto.Response.Full convert(Livestream source) {
        return new LivestreamDto.Response.Full(
                source.getId().getStreamer(),
                URI.create(source.getUrl()),
                source.getStartDate(),
                source.getEndDate(),
                source.getId().getGameId()
        );
    }
}
