package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveLivestreamResponse;
import com.wilton.playground.domain.game.Livestream;
import org.springframework.core.convert.converter.Converter;

public class LivestreamToSaveLivestreamResponse implements Converter<Livestream, SaveLivestreamResponse> {
    @Override
    public SaveLivestreamResponse convert(Livestream source) {
        SaveLivestreamResponse destination = new SaveLivestreamResponse();
        destination.setGameId(source.getId().getGameId());
        destination.setUrl(source.getUrl());
        destination.setStartDate(source.getStartDate());
        return destination;
    }
}
