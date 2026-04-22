package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.UpdateLeaguePlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateLeaguePlaceholderPlayerInputGraphQLDtoToUpdateRequest
        implements Converter<UpdateLeaguePlaceholderPlayerInputGraphQLDto, UpdateLeaguePlaceholderPlayerRequest> {

    @Override
    public @Nullable UpdateLeaguePlaceholderPlayerRequest convert(UpdateLeaguePlaceholderPlayerInputGraphQLDto source) {
        return new UpdateLeaguePlaceholderPlayerRequest(source.playerId(), source.displayName());
    }
}
