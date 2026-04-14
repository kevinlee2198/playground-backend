package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(PlayerController.class)
class PlayerControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private UserPreferencesService userPreferencesService;

    @MockitoBean
    private ConversionService conversionService;

    // =========================================================================
    // Query: player
    // =========================================================================

    @Test
    void player_returnsPlayer() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Player player = new Player();
        player.setId(1L);

        PlayerGraphQLDto dto = new PlayerGraphQLDto(1L, 25, null, null, 1L);

        when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        stubNoBlockedUsers(1L);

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
        var principal = TestConstants.principal(10L);
        setAuthentication(principal);

        Player player = new Player();
        player.setId(1L);

        PlayerGraphQLDto dto = new PlayerGraphQLDto(1L, null, null, null, 20L);

        when(playerService.getPlayerStrict(1L, principal)).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(dto);
        stubBlockedUser(10L, 20L);

        graphQlTester.document("""
                        query {
                          player(id: 1) {
                            id
                          }
                        }
                        """).execute().path("player").valueIsNull();
    }

    // =========================================================================
    // Mutation: updatePlayer
    // =========================================================================

    @Test
    void updatePlayer_returnsResponse() {
        var principal = TestConstants.principal(5L);
        setAuthentication(principal);

        Player player = new Player();
        player.setId(20L);

        PlayerGraphQLDto playerDto = new PlayerGraphQLDto(20L, 28, null, null, null);

        when(conversionService.convert(any(), eq(UpdatePlayerRequest.class))).thenReturn(null);
        when(playerService.updatePlayer(any(), eq(principal))).thenReturn(player);
        when(conversionService.convert(player, PlayerGraphQLDto.class)).thenReturn(playerDto);

        graphQlTester
                .document("""
                        mutation {
                          updatePlayer(input: { age: 28 }) {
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
}
