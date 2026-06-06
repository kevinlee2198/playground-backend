package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.CreateLeagueInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateLeagueInputGraphQLDtoToCreateLeagueRequest
        implements Converter<CreateLeagueInputGraphQLDto, CreateLeagueRequest> {

    @Override
    public @Nullable CreateLeagueRequest convert(CreateLeagueInputGraphQLDto source) {
        return new CreateLeagueRequest(
                source.organizationId(),
                source.name(),
                source.sportType(),
                source.sportSubtype(),
                source.description(),
                source.visibility(),
                source.timezone(),
                source.logoResourceId(),
                LeagueGameDefaultsInputGraphQLDtoToLeagueGameDefaults.toLeagueGameDefaults(source.gameDefaults()));
    }
}
