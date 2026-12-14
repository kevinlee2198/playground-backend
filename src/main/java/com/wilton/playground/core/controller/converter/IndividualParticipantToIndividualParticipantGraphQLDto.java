package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.domain.IndividualParticipant;
import org.springframework.core.convert.converter.Converter;

public class IndividualParticipantToIndividualParticipantGraphQLDto
        implements Converter<IndividualParticipant, IndividualParticipantGraphQLDto> {

    @Override
    public IndividualParticipantGraphQLDto convert(IndividualParticipant source) {
        IndividualParticipantGraphQLDto destination = new IndividualParticipantGraphQLDto();
        destination.setId(source.getId());
        destination.setGameId(source.getGame().getId());
        destination.setUserId(source.getUserId());
        destination.setGuestParticipantId(source.getGuestParticipantId());
        return destination;
    }
}
