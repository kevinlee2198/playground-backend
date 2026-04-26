package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateLeagueTeamInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateLeagueTeamInputGraphQLDtoToCreateLeagueTeamRequest
        implements Converter<CreateLeagueTeamInputGraphQLDto, CreateLeagueTeamRequest> {

    @Override
    public @Nullable CreateLeagueTeamRequest convert(CreateLeagueTeamInputGraphQLDto source) {
        return new CreateLeagueTeamRequest(source.seasonId(), source.name(), source.color());
    }
}
