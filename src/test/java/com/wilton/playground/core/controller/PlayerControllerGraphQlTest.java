package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreatePlayerRequest;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(PlayerController.class)
class PlayerControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // Query: player
    // =========================================================================

    @Test
    void player_returnsPlayer() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        Player player = new Player();
        player.setId(1L);

        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setAge(25);
        dto.setUserId("some-user");

        when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        stubNoBlockedUsers("user-1");

        graphQlTester
                .document("""
                        query {
                          player(id: 1) {
                            id
                            age
                          }
                        }
                        """)
                .execute()
                .path("player.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("player.age")
                .entity(Integer.class)
                .isEqualTo(25);
    }

    @Test
    void player_returnsNull_whenBlocked() {
        var principal = createPrincipal("viewer-1");
        setAuthentication(principal);

        Player player = new Player();
        player.setId(1L);

        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(1L);
        dto.setUserId("blocked-user");

        when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        stubBlockedUser("viewer-1", "blocked-user");

        graphQlTester.document("""
                        query {
                          player(id: 1) {
                            id
                          }
                        }
                        """).execute().path("player").valueIsNull();
    }

    @Test
    void currentPlayer_returnsPlayer() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        Player player = new Player();
        player.setId(42L);

        PlayerGraphQLDto dto = new PlayerGraphQLDto();
        dto.setId(42L);
        dto.setAge(30);

        when(playerService.getPlayer(principal)).thenReturn(Optional.of(player));
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document("""
                        query {
                          currentPlayer {
                            id
                            age
                          }
                        }
                        """)
                .execute()
                .path("currentPlayer.id")
                .entity(String.class)
                .isEqualTo("42")
                .path("currentPlayer.age")
                .entity(Integer.class)
                .isEqualTo(30);
    }

    // =========================================================================
    // Mutation: createPlayer
    // =========================================================================

    @Test
    void createPlayer_returnsResponse() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        Player player = new Player();
        player.setId(10L);

        PlayerGraphQLDto playerDto = new PlayerGraphQLDto();
        playerDto.setId(10L);

        when(conversionService.convert(any(), eq(CreatePlayerRequest.class))).thenReturn(null);
        when(playerService.createPlayer(any(), eq(principal))).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(playerDto);

        graphQlTester
                .document("""
                        mutation {
                          createPlayer(input: { age: 22 }) {
                            ... on CreatePlayerResponse {
                              player {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createPlayer.player.id")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void createPlayer_returnsError_whenDuplicate() {
        var principal = createPrincipal("user-4");
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(CreatePlayerRequest.class))).thenReturn(null);
        when(playerService.createPlayer(any(), eq(principal)))
                .thenThrow(new DataIntegrityViolationException("Player already exists"));

        graphQlTester
                .document("""
                        mutation {
                          createPlayer(input: {}) {
                            ... on PlayerAlreadyExistsError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("createPlayer.message")
                .entity(String.class)
                .isEqualTo("Player already exists");
    }

    // =========================================================================
    // Mutation: updatePlayer
    // =========================================================================

    @Test
    void updatePlayer_returnsResponse() {
        var principal = createPrincipal("user-5");
        setAuthentication(principal);

        Player player = new Player();
        player.setId(20L);

        PlayerGraphQLDto playerDto = new PlayerGraphQLDto();
        playerDto.setId(20L);
        playerDto.setAge(28);

        when(conversionService.convert(any(), eq(UpdatePlayerRequest.class))).thenReturn(null);
        when(playerService.updatePlayer(any(), eq(principal))).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(playerDto);

        graphQlTester
                .document("""
                        mutation {
                          updatePlayer(input: { id: 20, age: 28 }) {
                            ... on UpdatePlayerResponse {
                              player {
                                id
                                age
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updatePlayer.player.id")
                .entity(String.class)
                .isEqualTo("20")
                .path("updatePlayer.player.age")
                .entity(Integer.class)
                .isEqualTo(28);
    }

    @Test
    void updatePlayer_returnsError_whenNotFound() {
        var principal = createPrincipal("user-6");
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(UpdatePlayerRequest.class))).thenReturn(null);
        when(playerService.updatePlayer(any(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("player", "id", 20L));

        graphQlTester
                .document("""
                        mutation {
                          updatePlayer(input: { id: 20 }) {
                            ... on PlayerNotFoundError {
                              message
                              playerId
                            }
                          }
                        }
                        """)
                .execute()
                .path("updatePlayer.message")
                .entity(String.class)
                .matches(msg -> msg.contains("player"))
                .path("updatePlayer.playerId")
                .entity(String.class)
                .isEqualTo("20");
    }

    // =========================================================================
    // Mutation: deletePlayer
    // =========================================================================

    @Test
    void deletePlayer_returnsResponse() {
        var principal = createPrincipal("user-7");
        setAuthentication(principal);

        graphQlTester
                .document("""
                        mutation {
                          deletePlayer(input: { id: 30 }) {
                            ... on DeletePlayerResponse {
                              id
                            }
                          }
                        }
                        """)
                .execute()
                .path("deletePlayer.id")
                .entity(String.class)
                .isEqualTo("30");
    }

    @Test
    void deletePlayer_returnsError_whenNotFound() {
        var principal = createPrincipal("user-8");
        setAuthentication(principal);

        doThrow(new ResourceNotFoundException("player", "id", 99L))
                .when(playerService)
                .deletePlayer(eq(99L), eq(principal));

        graphQlTester
                .document("""
                        mutation {
                          deletePlayer(input: { id: 99 }) {
                            ... on PlayerNotFoundError {
                              message
                              playerId
                            }
                          }
                        }
                        """)
                .execute()
                .path("deletePlayer.message")
                .entity(String.class)
                .matches(msg -> msg.contains("player"))
                .path("deletePlayer.playerId")
                .entity(String.class)
                .isEqualTo("99");
    }
}
