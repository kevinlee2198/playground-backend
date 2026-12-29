package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateSeasonInputGraphQLDtoToCreateSeasonRequest
        implements Converter<CreateSeasonInputGraphQLDto, CreateSeasonRequest> {

    @Override
    public CreateSeasonRequest convert(CreateSeasonInputGraphQLDto source) {
        return new CreateSeasonRequest(
                source.requestId(), source.leagueId(), source.name(), source.startDate(), source.endDate());
    }
}
