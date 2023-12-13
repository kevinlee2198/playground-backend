package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PlayerApiServiceImplTest {
    private AutoCloseable closeable;
    private PlayerApiServiceImpl playerApiService;
    @Mock
    private PlayerService playerService;
    @Mock
    private ConversionService conversionService;
    private Jwt principal;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        playerApiService = new PlayerApiServiceImpl(playerService, conversionService);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetPlayerById() {
        Player player = new Player();
        player.setId(1L);
        when(playerService.getPlayer(anyLong())).thenReturn(Optional.of(player));

        PlayerDto.Response.Full expected = new PlayerDto.Response.Full(
                1L,
                "",
                "",
                23,
                180F,
                67F
        );
        when(conversionService.convert(player, PlayerDto.Response.Full.class)).thenReturn(expected);

        PlayerDto.Response.Full returnedPlayer = playerApiService.getPlayer(1L);
        assertNotNull(returnedPlayer);
    }

    @Test
    public void testCreateNewPlayer() {
        PlayerDto.Request.Save request = new PlayerDto.Request.Save(
                "Kevin",
                "Lee",
                23,
                80F,
                180F
        );

        PlayerSaveRequest playerSaveRequest = new PlayerSaveRequest();
        playerSaveRequest.setFirstName(request.firstName());
        playerSaveRequest.setLastName(request.lastName());
        playerSaveRequest.setAge(request.age());
        playerSaveRequest.setHeight(request.height());
        playerSaveRequest.setWeight(request.weight());

        Player savedPlayer = new Player();
        savedPlayer.setFirstName(request.firstName());
        savedPlayer.setLastName(request.lastName());
        savedPlayer.setAge(request.age());
        savedPlayer.setHeight(request.height());
        savedPlayer.setWeight(request.weight());
        savedPlayer.setId(10L);

        PlayerDto.Response.Full expected = new PlayerDto.Response.Full(
                10L,
                request.firstName(),
                request.lastName(),
                request.age(),
                request.height(),
                request.weight()
        );

        when(playerService.savePlayer(any(), any(PlayerSaveRequest.class))).thenReturn(savedPlayer);
        when(conversionService.convert(request, PlayerSaveRequest.class)).thenReturn(playerSaveRequest);
        when(conversionService.convert(savedPlayer, PlayerDto.Response.Full.class)).thenReturn(expected);

        PlayerDto.Response.Full savedDto = playerApiService.createNewPlayer(principal, request);

        assertEquals(expected.id(), savedDto.id());
        assertEquals(expected.firstName(), savedDto.firstName());
        assertEquals(expected.lastName(), savedDto.lastName());
        assertEquals(expected.age(), savedDto.age());
        assertEquals(expected.height(), savedDto.height());
        assertEquals(expected.weight(), savedDto.weight());
        assertEquals(expected.id(), savedDto.id());
    }

    @Test
    public void testSavePlayer() {
        PlayerDto.Request.Save request = new PlayerDto.Request.Save(
                "Kevin",
                "Lee",
                23,
                80F,
                180F
        );

        PlayerSaveRequest playerSaveRequest = new PlayerSaveRequest();
        playerSaveRequest.setFirstName(request.firstName());
        playerSaveRequest.setLastName(request.lastName());
        playerSaveRequest.setAge(request.age());
        playerSaveRequest.setHeight(request.height());
        playerSaveRequest.setWeight(request.weight());
        playerSaveRequest.setId(10L);

        Player savedPlayer = new Player();
        savedPlayer.setFirstName(request.firstName());
        savedPlayer.setLastName(request.lastName());
        savedPlayer.setAge(request.age());
        savedPlayer.setHeight(request.height());
        savedPlayer.setWeight(request.weight());
        savedPlayer.setId(10L);

        PlayerDto.Response.Full expected = new PlayerDto.Response.Full(
                10L,
                request.firstName(),
                request.lastName(),
                request.age(),
                request.height(),
                request.weight()
        );

        when(playerService.savePlayer(any(), any(PlayerSaveRequest.class))).thenReturn(savedPlayer);
        when(conversionService.convert(request, PlayerSaveRequest.class)).thenReturn(playerSaveRequest);
        when(conversionService.convert(savedPlayer, PlayerDto.Response.Full.class)).thenReturn(expected);

        PlayerDto.Response.Full savedDto = playerApiService.savePlayer(principal, 1L, request);

        assertEquals(expected.id(), savedDto.id());
        assertEquals(expected.firstName(), savedDto.firstName());
        assertEquals(expected.lastName(), savedDto.lastName());
        assertEquals(expected.age(), savedDto.age());
        assertEquals(expected.height(), savedDto.height());
        assertEquals(expected.weight(), savedDto.weight());
        assertEquals(expected.id(), savedDto.id());
    }

    @Test
    public void testDeletePlayer() {
        final Long idToDelete = 2L;
        playerApiService.deletePlayer(principal, idToDelete);
        verify(playerService).deletePlayer(any(), eq(idToDelete));
    }
}
