package com.wilton.playground.league.competition.controller.converter;

import com.wilton.playground.league.competition.controller.dto.UpdateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class UpdateSeasonInputGraphQLDtoToUpdateSeasonRequest
        implements Converter<UpdateSeasonInputGraphQLDto, UpdateSeasonRequest> {

    @Override
    public @Nullable UpdateSeasonRequest convert(UpdateSeasonInputGraphQLDto source) {
        return new UpdateSeasonRequest(
                source.seasonId(), source.name(), source.startDate(), source.endDate(), source.expectedVersion());
    }
}
