package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.CreateIndividualParticipantInputGraphQLDto;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import org.springframework.core.convert.converter.Converter;

public class CreateIndividualParticipantInputGraphQLDtoToCreateIndividualParticipantRequest
        implements Converter<CreateIndividualParticipantInputGraphQLDto, CreateIndividualParticipantRequest> {
    @Override
    public CreateIndividualParticipantRequest convert(CreateIndividualParticipantInputGraphQLDto source) {
        CreateIndividualParticipantRequest destination = new CreateIndividualParticipantRequest();
        destination.setGameId(source.gameId());
        destination.setPlayerId(source.playerId());
        return destination;
    }
}
