package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.api.game.converter.TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest;
import com.wilton.playground.api.game.service.GameApiConversionService;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.Team;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.LivestreamService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.statistic.service.GameScoreService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.wilton.playground.common.game.GameStateConstants.GameState;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

public class GameApiServiceImplTest {
    private AutoCloseable closeable;
    private GameApiServiceImpl gameApiService;
    @Mock
    private GameService gameService;
    @Mock
    private GameScoreService gameScoreService;
    @Mock
    private LivestreamService livestreamService;
    @Mock
    private GameApiConversionService gameApiConversionService;
    private Jwt principal;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        gameApiService = new GameApiServiceImpl(gameService, gameScoreService, livestreamService, gameApiConversionService);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetGameById() {
        Game basketballGame = new Game();
        basketballGame.setId(1L);
        basketballGame.setSportType(SportType.BASKETBALL);
        when(gameService.getGame(1L)).thenReturn(Optional.of(basketballGame));

        GameDto.Response.Full expected = new GameDto.Response.Full(1L, Instant.now(), null, SportType.BASKETBALL, GameState.PENDING, null, null, Collections.emptySet());
        when(gameApiConversionService.convert(basketballGame, null, Collections.emptySet())).thenReturn(expected);

        GameDto.Response.Full returnedGame = gameApiService.getGame(1L);
        assertNotNull(returnedGame);
    }

    @Test
    public void testCreateGame() {
        GameDto.Request.Save saveRequest = new GameDto.Request.Save(
                Instant.now(),
                null,
                SportType.BASKETBALL,
                Set.of(
                        new TeamInstanceDto.Request.Save(null, "home team", "home team description", Set.of(3L), null, Collections.emptyMap()),
                        new TeamInstanceDto.Request.Save(null, "away team", "away team description", Set.of(4L), 5L, Collections.emptyMap())));

        TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest converter = new TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest();

        GameSaveRequest internalSaveRequest = new GameSaveRequest();
        internalSaveRequest.setStartDate(saveRequest.endDate());
        internalSaveRequest.setSportType(saveRequest.sportType());
        internalSaveRequest.addTeamInstanceSaveRequests(saveRequest.teamInstances().stream().map(converter::convert).collect(Collectors.toSet()));
        when(gameApiConversionService.convert(saveRequest)).thenReturn(internalSaveRequest);

        TeamInstance homeTeamInstance = new TeamInstance();
        Player player1 = new Player();
        player1.setId(1L);
        homeTeamInstance.setId(10L);
        homeTeamInstance.setName("home team");
        homeTeamInstance.setDescription("home team description");
        homeTeamInstance.addPlayer(player1);

        Team awayTeam = new Team();
        awayTeam.setId(5L);
        TeamInstance awayTeamInstance = new TeamInstance();
        Player player2 = new Player();
        player2.setId(2L);
        awayTeamInstance.setId(11L);
        awayTeamInstance.setName("away team");
        awayTeamInstance.setDescription("away team description");
        awayTeamInstance.addPlayer(player2);
        awayTeamInstance.setTeam(awayTeam);
        Game game = new Game();
        game.setId(6L);
        game.setSportType(saveRequest.sportType());
        game.setStartDate(saveRequest.startDate());
        game.setGameState(GameState.PENDING);
        game.addTeamInstances(Set.of(homeTeamInstance, awayTeamInstance));

        when(gameService.saveGame(any(), eq(internalSaveRequest))).thenReturn(game);

        GameDto.Response.Full expected = new GameDto.Response.Full(
                game.getId(),
                game.getStartDate(),
                null,
                game.getSportType(),
                game.getGameState(),
                Set.of(new TeamInstanceDto.Response.Full(10L, "home team", "home team description", Set.of(new PlayerDto.Response.Full(1L, "", "", 23, 180F, 50F)), null, Collections.emptyMap()),
                        new TeamInstanceDto.Response.Full(11L, "away team", "away team description", Set.of(new PlayerDto.Response.Full(4L, "", "", 52, 180F, 5180F)), 5L, Collections.emptyMap())),
                null,
                Collections.emptySet());
        when(gameApiConversionService.convert(eq(game), any(), any())).thenReturn(expected);

        GameDto.Response.Full response = gameApiService.createNewGame(principal, saveRequest);
        assertNotNull(response);
        assertEquals(expected.id(), response.id());
        assertEquals(expected.gameState(), response.gameState());
        assertEquals(expected.sportType(), response.sportType());
        assertEquals(expected.startDate(), response.startDate());
        assertEquals(response.teamInstances().size(), expected.teamInstances().size());
    }

    @Test
    public void testUpdateGame() {
        GameDto.Request.Save saveRequest = new GameDto.Request.Save(
                Instant.now(),
                null,
                SportType.BASKETBALL,
                Set.of(
                        new TeamInstanceDto.Request.Save(100L, "home team", "home team description", Set.of(3L), null, Collections.emptyMap()),
                        new TeamInstanceDto.Request.Save(101L, "away team", "away team description", Set.of(4L), 5L, Collections.emptyMap())));

        TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest converter = new TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest();

        GameSaveRequest internalSaveRequest = new GameSaveRequest();
        internalSaveRequest.setStartDate(saveRequest.endDate());
        internalSaveRequest.setSportType(saveRequest.sportType());
        internalSaveRequest.addTeamInstanceSaveRequests(saveRequest.teamInstances().stream().map(converter::convert).collect(Collectors.toSet()));
        when(gameApiConversionService.convert(saveRequest)).thenReturn(internalSaveRequest);

        TeamInstance homeTeamInstance = new TeamInstance();
        Player player1 = new Player();
        player1.setId(1L);
        homeTeamInstance.setId(10L);
        homeTeamInstance.setName("home team");
        homeTeamInstance.setDescription("home team description");
        homeTeamInstance.addPlayer(player1);

        Team awayTeam = new Team();
        awayTeam.setId(5L);
        TeamInstance awayTeamInstance = new TeamInstance();
        Player player2 = new Player();
        player2.setId(2L);
        awayTeamInstance.setId(11L);
        awayTeamInstance.setName("away team");
        awayTeamInstance.setDescription("away team description");
        awayTeamInstance.addPlayer(player2);
        awayTeamInstance.setTeam(awayTeam);
        Game game = new Game();
        game.setId(6L);
        game.setSportType(saveRequest.sportType());
        game.setStartDate(saveRequest.startDate());
        game.setGameState(GameState.PENDING);
        game.addTeamInstances(Set.of(homeTeamInstance, awayTeamInstance));

        when(gameService.saveGame(any(), eq(internalSaveRequest))).thenReturn(game);

        GameDto.Response.Full expected = new GameDto.Response.Full(
                game.getId(),
                game.getStartDate(),
                null,
                game.getSportType(),
                game.getGameState(),
                Set.of(new TeamInstanceDto.Response.Full(10L, "home team", "home team description", Set.of(new PlayerDto.Response.Full(1L, "", "", 23, 180F, 50F)), null, Collections.emptyMap()),
                        new TeamInstanceDto.Response.Full(11L, "away team", "away team description", Set.of(new PlayerDto.Response.Full(4L, "", "", 52, 180F, 5180F)), 5L, Collections.emptyMap())),
                null,
                Collections.emptySet());
        when(gameApiConversionService.convert(eq(game), any(), any())).thenReturn(expected);

        GameDto.Response.Full response = gameApiService.saveGame(principal, 6L, saveRequest);
        assertNotNull(response);
        assertEquals(expected.id(), response.id());
        assertEquals(expected.gameState(), response.gameState());
        assertEquals(expected.sportType(), response.sportType());
        assertEquals(expected.startDate(), response.startDate());
        assertEquals(response.teamInstances().size(), expected.teamInstances().size());
    }
}
