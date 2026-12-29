package com.wilton.playground.core.controller.converter;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.domain.GameSide;
import org.springframework.core.convert.converter.Converter;

public class GameSideToIndividualParticipantGraphQLDto implements Converter<GameSide, IndividualParticipantGraphQLDto> {

    @Override
    public IndividualParticipantGraphQLDto convert(GameSide source) {
        IndividualParticipantGraphQLDto destination = new IndividualParticipantGraphQLDto();
        destination.setId(source.getId());
        destination.setGameId(source.getGame().getId());
        return destination;
    }
}
