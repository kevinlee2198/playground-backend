package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.UpdateLeaguePlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateLeaguePlaceholderPlayerInputGraphQLDtoToUpdateRequest
        implements Converter<UpdateLeaguePlaceholderPlayerInputGraphQLDto, UpdateLeaguePlaceholderPlayerRequest> {

    @Override
    public UpdateLeaguePlaceholderPlayerRequest convert(UpdateLeaguePlaceholderPlayerInputGraphQLDto source) {
        return new UpdateLeaguePlaceholderPlayerRequest(source.playerId(), source.displayName());
    }
}
