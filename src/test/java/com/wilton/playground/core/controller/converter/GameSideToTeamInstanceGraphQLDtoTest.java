package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import org.junit.jupiter.api.Test;

class GameSideToTeamInstanceGraphQLDtoTest {

    private final GameSideToTeamInstanceGraphQLDto converter = new GameSideToTeamInstanceGraphQLDto();

    @Test
    void convert_mapsTheGameIdNotTheTeamId() {
        Game game = new Game();
        game.setId(9L);
        GameSide side = new GameSide();
        side.setId(5L);
        side.setGame(game);

        TeamInstanceGraphQLDto result = converter.convert(side);

        assertEquals(5L, result.getId());
        assertEquals(9L, result.getGameId());
    }
}
