package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.service.TeamInstanceService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GameServiceImplTest {
    private AutoCloseable closeable;
    @Mock
    private GameServiceImpl gameService;
    @Mock
    private GameRepository gameRepository;
    @Mock
    private TeamInstanceService teamInstanceService;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        gameService = new GameServiceImpl(gameRepository, teamInstanceService);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetGameById() {
        Game game = new Game();
        game.setId(1L);
        when(gameRepository.findById(1L)).thenReturn(Optional.of(game));

        Optional<Game> result = gameService.getGame(1L);
        assertTrue(result.isPresent());
        assertEquals(game.getId(), result.get().getId());
    }

    @Test
    public void testDeleteGame() {
        gameService.deleteGame(1L);
        verify(gameRepository).deleteById(1L);
    }

    @Test
    public void testSaveGame_create() {
        TeamInstanceSaveRequest homeTeam = new TeamInstanceSaveRequest(
                null, "Home Team", "Home Team Playing", Set.of(1L, 2L, 3L), null, Collections.emptyMap()
        );

        TeamInstanceSaveRequest awayTeam = new TeamInstanceSaveRequest(
                null, "Away Team", "Away Team Playing", Set.of(4L, 5L, 6L), null, Collections.emptyMap()
        );

        GameSaveRequest gameSaveRequest = new GameSaveRequest(
                null, Instant.now(), null, SportType.BASKETBALL, Set.of(homeTeam, awayTeam)
        );

        Game expected = new Game();
        expected.setId(10L);

        when(gameRepository.save(any(Game.class))).thenReturn(expected);
        Game result = gameService.saveGame(gameSaveRequest);
        assertEquals(expected.getId(), result.getId());
    }
}
