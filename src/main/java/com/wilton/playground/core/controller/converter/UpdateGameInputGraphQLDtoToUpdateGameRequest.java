package com.wilton.playground.core.controller.converter;

import static com.wilton.playground.common.util.ArgumentValueUtil.convertIfPresent;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import org.springframework.core.convert.converter.Converter;

public class UpdateGameInputGraphQLDtoToUpdateGameRequest
        implements Converter<UpdateGameInputGraphQLDto, UpdateGameRequest> {

    @Override
    public UpdateGameRequest convert(UpdateGameInputGraphQLDto source) {
        UpdateGameRequest destination = new UpdateGameRequest();
        destination.setId(source.id());
        destination.setDescription(source.description());
        destination.setLocalStart(source.localStart());
        destination.setPlace(convertIfPresent(source.place(), PlaceInputs::toPlace));
        destination.setCourt(convertIfPresent(source.court(), PlaceInputs::toCourt));
        destination.setVisibility(source.visibility());
        destination.setStatEntryMode(source.statEntryMode());
        destination.setPlaces(source.places());
        destination.setKind(source.kind());
        destination.setGroupId(source.groupId());
        destination.setMetadata(convertIfPresent(source.metadata(), GameMetadataInputGraphQLDto::metadata));
        return destination;
    }
}
