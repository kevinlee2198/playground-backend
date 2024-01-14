package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiConversionService;
import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.Team;
import com.wilton.playground.domain.game.TeamInstance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class GameApiConversionServiceImplTest {
    private AutoCloseable closeable;
    private GameApiConversionService gameApiConversionService;
    @Mock
    private ConversionService conversionService;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        gameApiConversionService = new GameApiConversionServiceImpl(conversionService);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testConvertGame() {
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

        GameDto.Response.Full response = gameApiConversionService.convert(game, null, null);
        assertNotNull(response);
        assertEquals(game.getId(), response.id());
        assertEquals(game.getSportType(), response.sportType());
        assertEquals(game.getGameState(), response.gameState());
        assertEquals(game.getStartDate(), response.startDate());
        assertEquals(game.getTeamInstances().size(), response.teamInstances().size());
    }
}
