package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateLeaguePlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateLeaguePlaceholderPlayerRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateLeaguePlaceholderPlayerInputGraphQLDtoToCreateRequest
        implements Converter<CreateLeaguePlaceholderPlayerInputGraphQLDto, CreateLeaguePlaceholderPlayerRequest> {

    @Override
    public CreateLeaguePlaceholderPlayerRequest convert(CreateLeaguePlaceholderPlayerInputGraphQLDto source) {
        return new CreateLeaguePlaceholderPlayerRequest(source.leagueId(), source.displayName());
    }
}
