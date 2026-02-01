package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;

public class CreateGameInputGraphQLDtoToCreateGameRequest
        implements Converter<CreateGameInputGraphQLDto, CreateGameRequest> {
    @Override
    public @Nullable CreateGameRequest convert(CreateGameInputGraphQLDto source) {
        CreateGameRequest destination = new CreateGameRequest();
        LocationInputGraphQlDtoToLocation locationConverter = new LocationInputGraphQlDtoToLocation();
        if (source.basketball() != null) {
            destination.setSportType(SportType.BASKETBALL);
            destination.setSportSubtype(source.basketball().subtype());
            destination.setStartDate(source.basketball().startDate());
            if (source.basketball().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.basketball().location()));
            }
        } else if (source.football() != null) {
            destination.setSportType(SportType.FOOTBALL);
            destination.setSportSubtype(source.football().subtype());
            destination.setStartDate(source.football().startDate());
            if (source.football().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.football().location()));
            }
        } else if (source.tennis() != null) {
            destination.setSportType(SportType.TENNIS);
            destination.setSportSubtype(source.tennis().subtype());
            destination.setStartDate(source.tennis().startDate());
            if (source.tennis().location() != null) {
                destination.setLocation(
                        locationConverter.convert(source.tennis().location()));
            }
        }
        return destination;
    }
}
