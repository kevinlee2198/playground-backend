package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.EndLivestreamResponse;
import com.wilton.playground.domain.game.Livestream;
import org.springframework.core.convert.converter.Converter;

import java.net.URI;

public class LivestreamToEndLivestreamResponse implements Converter<Livestream, EndLivestreamResponse> {
    @Override
    public EndLivestreamResponse convert(Livestream source) {
        EndLivestreamResponse destination = new EndLivestreamResponse();
        destination.setGameId(source.getId().getGameId());
        destination.setStreamer(source.getId().getStreamer());
        destination.setUrl(URI.create(source.getUrl()));
        destination.setStartDate(source.getStartDate());
        destination.setEndDate(source.getEndDate());
        return destination;
    }
}
