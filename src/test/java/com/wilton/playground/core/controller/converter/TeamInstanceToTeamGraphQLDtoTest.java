package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.wilton.playground.core.controller.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import org.junit.jupiter.api.Test;

class TeamInstanceToTeamGraphQLDtoTest {

    private final TeamInstanceToTeamGraphQLDto converter = new TeamInstanceToTeamGraphQLDto();

    @Test
    void convert_mapsTheGameIdNotTheTeamId() {
        Game game = new Game();
        game.setId(9L);
        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(5L);
        teamInstance.setGame(game);

        TeamInstanceGraphQLDto result = converter.convert(teamInstance);

        assertEquals(5L, result.getId());
        assertEquals(9L, result.getGameId());
    }
}
