package com.wilton.playground.api.game.converter;


import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.domain.Team;
import com.wilton.playground.game.domain.TeamInstance;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class GameModelToGameDtoResponseFullTest {
    GameToGameDtoResponseFull converter = new GameToGameDtoResponseFull();

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new Game()));
    }

    @Test
    public void testConvert() {
        Player player = new Player();
        player.setId(3L);
        player.setFirstName("Kevin");

        Team team = new Team();
        team.setId(5L);

        TeamInstance teamInstance = new TeamInstance();
        teamInstance.setId(1L);
        teamInstance.setName("some team instance");
        teamInstance.setDescription(" some description");
        teamInstance.addPlayer(player);
        teamInstance.setTeam(team);

        Game game = new Game();
        game.setId(10L);
        game.setGameState(GameStateConstants.GameState.PENDING);
        game.setSportType(SportType.BASKETBALL);
        game.setStartDate(Instant.now());
        game.addTeamInstances(Set.of(teamInstance));

        GameDto.Response.Full response = converter.convert(game);
        assertNotNull(response);
        assertEquals(game.getId(), response.id());
        assertEquals(game.getSportType(), response.sportType());
        assertEquals(game.getGameState(), response.gameState());
        assertEquals(game.getStartDate(), response.startDate());
        assertEquals(game.getTeamInstances().size(), response.teamInstances().size());
    }
}
