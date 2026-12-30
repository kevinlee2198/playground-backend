package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateLeagueInputGraphQLDtoToCreateLeagueRequest
        implements Converter<CreateLeagueInputGraphQLDto, CreateLeagueRequest> {

    @Override
    public CreateLeagueRequest convert(CreateLeagueInputGraphQLDto source) {
        return new CreateLeagueRequest(
                source.requestId(),
                source.organizationId(),
                source.name(),
                source.sportSubtype(),
                source.description(),
                source.visibility(),
                source.timezone(),
                source.gameDefaults().metadata(),
                source.firstSeasonName());
    }
}
