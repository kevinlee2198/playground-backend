package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateGameInputGraphQLDtoToCreateGameRequest
        implements Converter<CreateGameInputGraphQLDto, CreateGameRequest> {
    @Override
    public CreateGameRequest convert(CreateGameInputGraphQLDto source) {
        CreateGameRequest destination = new CreateGameRequest();
        destination.setRequestId(source.requestId());
        destination.setMetadata(source.sport().metadata());
        destination.setLocalStart(source.localStart());
        destination.setTimeZone(source.timeZone());
        destination.setDescription(source.description());
        destination.setPlace(PlaceInputs.toPlace(source));
        destination.setPlaces(source.places());
        destination.setGroupId(source.groupId());
        if (source.visibility() != null) {
            destination.setVisibility(source.visibility());
        } else if (source.groupId() != null) {
            destination.setVisibility(GameVisibility.PRIVATE);
        }
        if (source.statEntryMode() != null) {
            destination.setStatEntryMode(source.statEntryMode());
        }
        return destination;
    }
}
