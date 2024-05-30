package com.wilton.playground.game.service.impl;

import com.wilton.playground.common.security.CommonClaims;
import com.wilton.playground.common.security.PermissionService;
import com.wilton.playground.common.security.PlaygroundResourceAction;
import com.wilton.playground.common.security.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.dto.PermissionPrincipal;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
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
    @Mock
    private PermissionService permissionService;
    @Mock
    private ConversionService conversionService;
    private Jwt principal;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        playerService = new PlayerServiceImpl(playerRepository, permissionService, conversionService);

        Map<PlaygroundResourceAction, Boolean> permissionMap = new HashMap<>();
        permissionMap.put(PlaygroundResourceAction.READ, true);
        permissionMap.put(PlaygroundResourceAction.CREATE, true);
        permissionMap.put(PlaygroundResourceAction.UPDATE, true);
        permissionMap.put(PlaygroundResourceAction.DELETE, true);
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class))).thenReturn(permissionMap);

        String tokenValue = "token-value";
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(6, ChronoUnit.DAYS);
        Map<String, Object> headers = Collections.singletonMap("some-header", "header-value");
        Map<String, Object> claims = Collections.singletonMap(CommonClaims.EMAIL, "user@email.com");
        principal = new Jwt(tokenValue, issuedAt, expiresAt, headers, claims);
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
    public void testSavePlayer_create() {
        PlayerSaveRequest request = new PlayerSaveRequest(
                null, "Kevin", "Lee", 24, 80F, 180F, null
        );

        Player expected = new Player();
        expected.setFirstName(request.getFirstName());
        expected.setLastName(request.getLastName());
        expected.setAge(request.getAge());
        expected.setHeight(request.getHeight());
        expected.setWeight(request.getWeight());
        when(conversionService.convert(request, Player.class)).thenReturn(expected);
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
        Player player = new Player();
        player.setId(idToDelete);
        Optional<Player> playerOptional = Optional.of(player);
        when(playerRepository.findById(anyLong())).thenReturn(playerOptional);

        playerService.deletePlayer(principal, idToDelete);
        verify(playerRepository).delete(player);
    }
}
