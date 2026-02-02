package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.service.dto.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.FootballGameMetadataRequest;
import com.wilton.playground.core.service.dto.GameMetadataRequest;
import com.wilton.playground.core.service.dto.TennisGameMetadataRequest;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.graphql.data.ArgumentValue;

public class UpdateGameInputGraphQLDtoToUpdateGameRequest
        implements Converter<UpdateGameInputGraphQLDto, UpdateGameRequest> {
    @Override
    public @Nullable UpdateGameRequest convert(UpdateGameInputGraphQLDto source) {
        UpdateGameRequest destination = new UpdateGameRequest();
        destination.setId(source.id());
        destination.setStartDate(source.startDate());
        destination.setEndDate(ArgumentValue.omitted());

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

    private GameMetadataRequest convertMetadataInput(GameMetadataInputGraphQLDto input) {
        if (input.basketball() != null) {
            return new BasketballGameMetadataRequest(
                    input.basketball().subtype(), input.basketball().periods());
        } else if (input.tennis() != null) {
            return new TennisGameMetadataRequest(
                    input.tennis().subtype(),
                    input.tennis().bestOf(),
                    input.tennis().tiebreakFinalSet());
        } else if (input.football() != null) {
            return new FootballGameMetadataRequest(
                    input.football().subtype(), input.football().periods());
        }
        return null;
    }
}
