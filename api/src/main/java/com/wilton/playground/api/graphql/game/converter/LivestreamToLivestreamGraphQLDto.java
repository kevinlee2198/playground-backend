package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.LivestreamGraphQLDto;
import com.wilton.playground.domain.game.Livestream;
import org.springframework.core.convert.converter.Converter;

import java.net.URI;

public class LivestreamToLivestreamGraphQLDto implements Converter<Livestream, LivestreamGraphQLDto> {
    @Override
    public LivestreamGraphQLDto convert(Livestream source) {
        return new LivestreamGraphQLDto(
                source.getId().getStreamer(),
                source.getId().getGameId(),
                URI.create(source.getUrl()),
                source.getStartDate(),
                source.getEndDate()
        );
    }
}
