package com.wilton.playground.core.controller.converter;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import java.util.function.Function;
import org.springframework.core.convert.converter.Converter;
import org.springframework.graphql.data.ArgumentValue;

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
        destination.setMetadata(convertIfPresent(source.metadata(), GameMetadataInputGraphQLDto::metadata));
        return destination;
    }

    private static <T, R> ArgumentValue<R> convertIfPresent(ArgumentValue<T> source, Function<T, R> conversion) {
        if (source == null || source.isOmitted()) {
            return ArgumentValue.omitted();
        }
        return ArgumentValue.ofNullable(source.isEmpty() ? null : conversion.apply(source.value()));
    }
}
