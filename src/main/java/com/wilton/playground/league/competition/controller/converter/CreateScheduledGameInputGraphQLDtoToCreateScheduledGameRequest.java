package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateScheduledGameInputGraphQLDtoToCreateScheduledGameRequest
        implements Converter<CreateScheduledGameInputGraphQLDto, CreateScheduledGameRequest> {

    @Override
    public @Nullable CreateScheduledGameRequest convert(CreateScheduledGameInputGraphQLDto source) {
        CreateScheduledGameRequest request = new CreateScheduledGameRequest();
        request.setLeagueId(source.leagueId());
        request.setSeasonId(source.seasonId());
        request.setHomeTeamId(source.homeTeamId());
        request.setAwayTeamId(source.awayTeamId());
        request.setStartDate(source.startDate());
        request.setDescription(source.description());
        if (source.location() != null) {
            request.setLocation(new LocationInputGraphQlDtoToLocation().convert(source.location()));
        }
        request.setVisibility(source.visibility() != null ? source.visibility() : GameVisibility.PUBLIC);
        return request;
    }
}
