package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateSeasonInputGraphQLDtoToCreateSeasonRequest
        implements Converter<CreateSeasonInputGraphQLDto, CreateSeasonRequest> {

    @Override
    public @Nullable CreateSeasonRequest convert(CreateSeasonInputGraphQLDto source) {
        return new CreateSeasonRequest(source.leagueId(), source.name(), source.startDate(), source.endDate());
    }
}
