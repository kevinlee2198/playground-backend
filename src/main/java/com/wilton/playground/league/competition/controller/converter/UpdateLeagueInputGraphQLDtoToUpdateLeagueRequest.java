package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.UpdateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateLeagueInputGraphQLDtoToUpdateLeagueRequest
        implements Converter<UpdateLeagueInputGraphQLDto, UpdateLeagueRequest> {

    @Override
    public @Nullable UpdateLeagueRequest convert(UpdateLeagueInputGraphQLDto source) {
        return new UpdateLeagueRequest(
                source.leagueId(),
                source.name(),
                source.description(),
                source.visibility(),
                source.timezone(),
                source.logoResourceId(),
                source.expectedVersion());
    }
}
