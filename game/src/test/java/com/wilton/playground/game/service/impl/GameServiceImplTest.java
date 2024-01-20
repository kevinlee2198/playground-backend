package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.security.PermissionService;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.game.repository.GameRepository;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GameServiceImplTest {
    private AutoCloseable closeable;
    @Mock
    private GameServiceImpl gameService;
    @Mock
    private GameRepository gameRepository;
    @Mock
    private PlayerRepository playerRepository;
    @Mock
    private TeamRepository teamRepository;
    @Mock
    private PermissionService permissionService;
    @Mock
    private ConversionService conversionService;
    @Captor
    private ArgumentCaptor<Game> gameArgumentCaptor;
    private Jwt principal;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        gameService = new GameServiceImpl(gameRepository, playerRepository, teamRepository, permissionService, conversionService);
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
        gameService.deleteGame(principal, 1L);
        verify(gameRepository).deleteById(1L);
    }

    @Test
    public void testSaveGame_create() {
        TeamInstanceSaveRequest homeTeam = new TeamInstanceSaveRequest();
        homeTeam.setName("Home Team");
        homeTeam.setDescription("Home Team Playing");
        homeTeam.setPlayerIds(Set.of(1L, 2L, 3L));

        TeamInstanceSaveRequest awayTeam = new TeamInstanceSaveRequest();
        awayTeam.setName("Away Team");
        awayTeam.setDescription("Away Team Playing");
        awayTeam.setPlayerIds(Set.of(4L, 5L, 6L));

        GameSaveRequest gameSaveRequest = new GameSaveRequest();
        gameSaveRequest.addTeamInstanceSaveRequests(Set.of(homeTeam, awayTeam));
        gameSaveRequest.setStartDate(Instant.now());

        Game expected = new Game();
        expected.setId(10L);

        when(conversionService.convert(gameSaveRequest, Game.class)).thenReturn(expected);

        when(playerRepository.getReferenceById(anyLong())).thenAnswer(invocationOnMock -> {
            Player player = new Player();
            player.setId(invocationOnMock.getArgument(0));
            return player;
        });
        when(gameRepository.save(any(Game.class))).thenReturn(expected);
        Game result = gameService.saveGame(principal, gameSaveRequest);
        assertEquals(expected.getId(), result.getId());

        verify(gameRepository).save(gameArgumentCaptor.capture());
        Game game = gameArgumentCaptor.getValue();
        assertEquals(2, game.getTeamInstances().size());
        for (TeamInstance teamInstance : game.getTeamInstances()) {
            assertNull(teamInstance.getId());
            assertEquals(3, teamInstance.getPlayers().size());
        }
    }

    @Test
    public void testUpdateGame_changeTeam() {
        TeamInstanceSaveRequest homeTeam = new TeamInstanceSaveRequest();
        homeTeam.setId(2L);
        homeTeam.setName("Home Team");
        homeTeam.setDescription("Home Team Playing");
        homeTeam.setPlayerIds(Set.of(1L, 2L, 3L));

        TeamInstanceSaveRequest awayTeam = new TeamInstanceSaveRequest();
        awayTeam.setName("Away Team");
        awayTeam.setDescription("Away Team Playing");
        awayTeam.setPlayerIds(Set.of(4L, 5L, 6L));

        GameSaveRequest gameSaveRequest = new GameSaveRequest();
        gameSaveRequest.addTeamInstanceSaveRequests(Set.of(homeTeam, awayTeam));
        gameSaveRequest.setStartDate(Instant.now());
        gameSaveRequest.setId(1L);

        Game existingGame = new Game();
        existingGame.setId(1L);
        TeamInstance existingTeamInstance = new TeamInstance();
        existingTeamInstance.setId(2L);
        existingTeamInstance.setName("Existing Game");
        existingTeamInstance.setDescription("I am already saved in the database");
        Player player1 = new Player();
        player1.setId(5L);
        Player player2 = new Player();
        player2.setId(6L);
        existingTeamInstance.setPlayers(Set.of(player1, player2));

        Set<TeamInstance> existingTeamInstances = new HashSet<>();
        existingTeamInstances.add(existingTeamInstance);
        existingGame.setTeamInstances(existingTeamInstances);

        when(gameService.getGame(1L)).thenReturn(Optional.of(existingGame));

        when(playerRepository.getReferenceById(anyLong())).thenAnswer(invocationOnMock -> {
            Player player = new Player();
            player.setId(invocationOnMock.getArgument(0));
            return player;
        });

        Game expected = new Game();
        expected.setId(10L);
        when(gameRepository.save(any(Game.class))).thenReturn(expected);
        Game result = gameService.saveGame(principal, gameSaveRequest);
        assertEquals(expected.getId(), result.getId());

        verify(gameRepository).save(gameArgumentCaptor.capture());
        Game game = gameArgumentCaptor.getValue();
        assertEquals(2, game.getTeamInstances().size());
    }
}
