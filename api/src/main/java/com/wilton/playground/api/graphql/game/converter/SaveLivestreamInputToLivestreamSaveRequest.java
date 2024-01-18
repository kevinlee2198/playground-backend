package com.wilton.playground.api.graphql.game.converter;

import com.wilton.playground.api.graphql.game.dto.SaveLivestreamInput;
import com.wilton.playground.game.service.dto.LivestreamSaveRequest;
import org.springframework.core.convert.converter.Converter;

import java.net.URI;

public class SaveLivestreamInputToLivestreamSaveRequest implements Converter<SaveLivestreamInput, LivestreamSaveRequest> {
    @Override
    public LivestreamSaveRequest convert(SaveLivestreamInput source) {
        LivestreamSaveRequest destination = new LivestreamSaveRequest();
        destination.setUrl(URI.create(source.url()));
        destination.setStartDate(source.startDate());
        destination.setGameId(source.gameId());
        return destination;
    }
}
