package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateScheduledGameInputGraphQLDtoToCreateScheduledGameRequest
        implements Converter<CreateScheduledGameInputGraphQLDto, CreateScheduledGameRequest> {

    @Override
    public @Nullable CreateScheduledGameRequest convert(CreateScheduledGameInputGraphQLDto source) {
        Location location =
                source.location() == null ? null : new LocationInputGraphQlDtoToLocation().convert(source.location());
        return new CreateScheduledGameRequest(
                source.leagueId(),
                source.seasonId(),
                source.homeTeamId(),
                source.awayTeamId(),
                source.startDate(),
                source.description(),
                location,
                source.visibility());
    }
}
