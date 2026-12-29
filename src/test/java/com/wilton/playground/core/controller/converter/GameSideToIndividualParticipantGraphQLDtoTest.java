package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.wilton.playground.core.controller.dto.IndividualParticipantGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import org.junit.jupiter.api.Test;

class GameSideToIndividualParticipantGraphQLDtoTest {

    private final GameSideToIndividualParticipantGraphQLDto converter = new GameSideToIndividualParticipantGraphQLDto();

    @Test
    void convert_mapsTheGameIdNotTheParticipantId() {
        Game game = new Game();
        game.setId(9L);
        GameSide side = new GameSide();
        side.setId(5L);
        side.setGame(game);

        IndividualParticipantGraphQLDto result = converter.convert(side);

        assertEquals(5L, result.getId());
        assertEquals(9L, result.getGameId());
    }
}
