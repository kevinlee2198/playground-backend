package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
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
                          updatePlayer(input: { age: 28 }) {
                            player {
                              id
                              age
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
