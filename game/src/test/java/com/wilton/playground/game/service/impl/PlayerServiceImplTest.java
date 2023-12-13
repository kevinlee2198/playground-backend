package com.wilton.playground.game.service.impl;

import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PlayerServiceImplTest {
    private AutoCloseable closeable;
    private PlayerService playerService;
    @Mock
    private PlayerRepository playerRepository;
    private Jwt principal;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        playerService = new PlayerServiceImpl(playerRepository);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetPlayerById() {
        Player player = new Player();
        player.setId(1L);
        Optional<Player> playerOptional = Optional.of(player);
        when(playerRepository.findById(anyLong())).thenReturn(playerOptional);

        Optional<Player> returnedPlayer = playerService.getPlayer(1L);
        assertTrue(returnedPlayer.isPresent());
        verify(playerRepository).findById(1L);
        verify(playerRepository, never()).findAll();
    }

    @Test
    public void testSavePlayer() {
        PlayerSaveRequest request = new PlayerSaveRequest(
                null, "Kevin", "Lee", 24, 80F, 180F
        );

        Player expected = new Player();
        expected.setFirstName(request.getFirstName());
        expected.setLastName(request.getLastName());
        expected.setAge(request.getAge());
        expected.setHeight(request.getHeight());
        expected.setWeight(request.getWeight());
        expected.setId(10L);
        when(playerRepository.save(any(Player.class))).thenReturn(expected);

        Player savedPlayer = playerService.savePlayer(principal, request);

        assertEquals(expected.getId(), savedPlayer.getId());
        assertEquals(expected.getFirstName(), savedPlayer.getFirstName());
        assertEquals(expected.getLastName(), savedPlayer.getLastName());
        assertEquals(expected.getAge(), savedPlayer.getAge());
        assertEquals(expected.getHeight(), savedPlayer.getHeight());
        assertEquals(expected.getWeight(), savedPlayer.getWeight());
        assertEquals(expected.getId(), savedPlayer.getId());
    }

    @Test
    public void testDeletePlayer() {
        final Long idToDelete = 2L;
        playerService.deletePlayer(principal, idToDelete);
        verify(playerRepository).deleteById(idToDelete);
    }
}
