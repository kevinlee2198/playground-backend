package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.LivestreamGraphQLDto;
import com.wilton.playground.domain.game.Livestream;
import org.springframework.core.convert.converter.Converter;

import java.net.URI;

public class LivestreamToLivestreamGraphQLDto implements Converter<Livestream, LivestreamGraphQLDto> {
    @Override
    public LivestreamGraphQLDto convert(Livestream source) {
        LivestreamGraphQLDto destination = new LivestreamGraphQLDto();
        destination.setStreamer(source.getId().getStreamer());
        destination.setUrl(URI.create(source.getUrl()));
        destination.setStartDate(source.getStartDate());
        destination.setEndDate(source.getEndDate());
        return destination;
    }
}
