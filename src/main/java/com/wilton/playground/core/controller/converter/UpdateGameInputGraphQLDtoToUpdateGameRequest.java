package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.LocationInputGraphQlDtoToLocation;
import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Location;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import org.springframework.core.convert.converter.Converter;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameInputGraphQLDtoToUpdateGameRequest
        implements Converter<UpdateGameInputGraphQLDto, UpdateGameRequest> {

    private final LocationInputGraphQlDtoToLocation locationConverter = new LocationInputGraphQlDtoToLocation();

    @Override
    public UpdateGameRequest convert(UpdateGameInputGraphQLDto source) {
        UpdateGameRequest destination = new UpdateGameRequest();
        destination.setId(source.id());
        destination.setDescription(source.description());
        destination.setLocalStart(source.localStart());
        destination.setLocation(convertLocation(source.location()));
        destination.setVisibility(source.visibility());
        destination.setStatEntryMode(source.statEntryMode());
        destination.setMetadata(convertMetadata(source.metadata()));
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

    private ArgumentValue<GameMetadataUpdate> convertMetadata(ArgumentValue<GameMetadataInputGraphQLDto> source) {
        if (source == null || source.isOmitted()) {
            return ArgumentValue.omitted();
        } else if (source.isEmpty()) {
            return ArgumentValue.ofNullable(null);
        } else {
            return ArgumentValue.ofNullable(source.value().metadata());
        }
    }
}
