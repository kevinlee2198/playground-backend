package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateScheduledGameInputGraphQLDtoToCreateScheduledGameRequest
        implements Converter<CreateScheduledGameInputGraphQLDto, CreateScheduledGameRequest> {

    @Override
    public CreateScheduledGameRequest convert(CreateScheduledGameInputGraphQLDto source) {
        return new CreateScheduledGameRequest(
                source.leagueId(),
                source.seasonId(),
                source.homeTeamId(),
                source.awayTeamId(),
                source.localStart(),
                source.description(),
                PlaceInputs.toPlace(source),
                source.visibility());
    }
}
