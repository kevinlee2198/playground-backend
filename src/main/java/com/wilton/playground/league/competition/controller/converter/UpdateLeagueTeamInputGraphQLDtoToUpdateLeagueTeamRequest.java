package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.UpdateLeagueTeamInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateLeagueTeamInputGraphQLDtoToUpdateLeagueTeamRequest
        implements Converter<UpdateLeagueTeamInputGraphQLDto, UpdateLeagueTeamRequest> {

    @Override
    public @Nullable UpdateLeagueTeamRequest convert(UpdateLeagueTeamInputGraphQLDto source) {
        return new UpdateLeagueTeamRequest(source.teamId(), source.name(), source.color(), source.expectedVersion());
    }
}
