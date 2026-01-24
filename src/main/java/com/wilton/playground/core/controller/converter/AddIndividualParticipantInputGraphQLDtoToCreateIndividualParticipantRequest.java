package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.AddIndividualParticipantInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import org.springframework.core.convert.converter.Converter;

public class AddIndividualParticipantInputGraphQLDtoToCreateIndividualParticipantRequest
        implements Converter<AddIndividualParticipantInputGraphQLDto, CreateIndividualParticipantRequest> {
    @Override
    public CreateIndividualParticipantRequest convert(AddIndividualParticipantInputGraphQLDto source) {
        CreateIndividualParticipantRequest destination = new CreateIndividualParticipantRequest();
        destination.setGameId(source.gameId());
        destination.setPlayerId(source.playerId());
        return destination;
    }
}
