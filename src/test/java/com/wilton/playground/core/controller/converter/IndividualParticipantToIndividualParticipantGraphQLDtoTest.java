package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import org.junit.jupiter.api.Test;

class IndividualParticipantToIndividualParticipantGraphQLDtoTest {

    private final IndividualParticipantToIndividualParticipantGraphQLDto converter =
            new IndividualParticipantToIndividualParticipantGraphQLDto();

    @Test
    void convert_mapsTheGameIdNotTheParticipantId() {
        Game game = new Game();
        game.setId(9L);
        IndividualParticipant participant = new IndividualParticipant();
        participant.setId(5L);
        participant.setGame(game);

        IndividualParticipantGraphQLDto result = converter.convert(participant);

        assertEquals(5L, result.getId());
        assertEquals(9L, result.getGameId());
    }
}
