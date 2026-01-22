package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.SportType.SportSubtype;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateGameInputGraphQLDtoToCreateGameRequest
        implements Converter<CreateGameInputGraphQLDto, CreateGameRequest> {
    @Override
    public @Nullable CreateGameRequest convert(CreateGameInputGraphQLDto source) {
        CreateGameRequest destination = new CreateGameRequest();
        if (source.basketball() != null) {
            destination.setSportType(SportType.BASKETBALL);
            destination.setSportSubtype(source.basketball().subtype());
            destination.setStartDate(source.basketball().startDate());
        } else if (source.football() != null) {
            destination.setSportType(SportType.FOOTBALL);
            destination.setSportSubtype(source.football().subtype());
            destination.setStartDate(source.football().startDate());
        } else if (source.tennis() != null) {
            destination.setSportType(SportType.TENNIS);
            destination.setSportSubtype(source.tennis().subtype());
            destination.setStartDate(source.tennis().startDate());
        }

        validateSportSubtype(destination.getSportType(), destination.getSportSubtype());
        return destination;
    }

    private void validateSportSubtype(SportType sportType, SportSubtype sportSubtype) {
        if (!sportType.getSubtypes().contains(sportSubtype)) {
            throw new IllegalArgumentException("Sport " + sportType + " does not support " + sportSubtype);
        }
    }
}
