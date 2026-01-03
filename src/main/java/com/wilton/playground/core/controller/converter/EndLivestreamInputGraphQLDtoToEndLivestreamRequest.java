package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.EndLivestreamInputGraphQLDto;
import com.wilton.playground.core.service.dto.EndLivestreamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class EndLivestreamInputGraphQLDtoToEndLivestreamRequest
        implements Converter<EndLivestreamInputGraphQLDto, EndLivestreamRequest> {
    @Override
    public @Nullable EndLivestreamRequest convert(EndLivestreamInputGraphQLDto source) {
        EndLivestreamRequest destination = new EndLivestreamRequest();
        destination.setGameId(source.gameId());
        return destination;
    }
}
