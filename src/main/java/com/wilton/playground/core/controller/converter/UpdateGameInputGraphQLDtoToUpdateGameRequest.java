package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.service.dto.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.GameMetadataRequest;
import com.wilton.playground.core.service.dto.PickleballGameMetadataRequest;
import com.wilton.playground.core.service.dto.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameInputGraphQLDtoToUpdateGameRequest
        implements Converter<UpdateGameInputGraphQLDto, UpdateGameRequest> {

    private final LocationInputGraphQlDtoToLocation locationConverter = new LocationInputGraphQlDtoToLocation();

    @Override
    public @Nullable UpdateGameRequest convert(UpdateGameInputGraphQLDto source) {
        UpdateGameRequest destination = new UpdateGameRequest();
        destination.setId(source.id());
        destination.setDescription(source.description());
        destination.setStartDate(source.startDate());
        destination.setEndDate(ArgumentValue.omitted());
        destination.setLocation(convertLocation(source.location()));
        destination.setVisibility(source.visibility());
        destination.setStatEntryMode(source.statEntryMode());

        if (source.metadata() != null && source.metadata().isPresent()) {
            GameMetadataInputGraphQLDto metadataInput = source.metadata().value();
            if (metadataInput != null) {
                GameMetadataRequest metadataRequest = convertMetadataInput(metadataInput);
                destination.setMetadata(ArgumentValue.ofNullable(metadataRequest));
            } else {
                destination.setMetadata(ArgumentValue.ofNullable(null));
            }
        } else {
            destination.setMetadata(ArgumentValue.omitted());
        }

        return destination;
    }

    private ArgumentValue<Location> convertLocation(ArgumentValue<LocationInputGraphQLDto> source) {
        if (source.isPresent()) {
            LocationInputGraphQLDto locationInput = source.value();
            Location location = locationConverter.convert(locationInput);
            return ArgumentValue.ofNullable(location);
        } else if (source.isEmpty()) {
            return ArgumentValue.ofNullable(null);
        } else {
            return ArgumentValue.omitted();
        }
    }

    private GameMetadataRequest convertMetadataInput(GameMetadataInputGraphQLDto input) {
        if (input.baseball() != null) {
            return new BaseballGameMetadataRequest(input.baseball().innings());
        } else if (input.basketball() != null) {
            return new BasketballGameMetadataRequest(
                    input.basketball().format(), input.basketball().periods());
        } else if (input.tennis() != null) {
            return new TennisGameMetadataRequest(
                    input.tennis().format(),
                    input.tennis().bestOf(),
                    input.tennis().tiebreakFinalSet());
        } else if (input.football() != null) {
            return new FootballGameMetadataRequest(
                    input.football().format(), input.football().periods());
        } else if (input.pickleball() != null) {
            return new PickleballGameMetadataRequest(
                    input.pickleball().format(),
                    input.pickleball().bestOf(),
                    input.pickleball().pointsPerGame(),
                    input.pickleball().winByTwo(),
                    input.pickleball().scoringType());
        }
        throw new IllegalArgumentException("GameMetadataInput must have exactly one sport field set");
    }
}
