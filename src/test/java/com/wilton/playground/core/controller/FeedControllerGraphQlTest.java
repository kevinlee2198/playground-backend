package com.wilton.playground.core.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.service.FollowingActivityFeedService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(FeedController.class)
class FeedControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private FollowingActivityFeedService feedService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Test
    void followingActivityFeed_returnsGames() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Game game = new Game();
        game.setId(10L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-03-15T18:00:00Z"));

        GameGraphQLDto dto = new GameGraphQLDto();
        dto.setId(10L);
        dto.setSportType(SportType.BASKETBALL);
        dto.setGameStatus(GameStatus.SCHEDULED);
        dto.setStartDate(Instant.parse("2026-03-15T18:00:00Z"));
        dto.setParticipationType(ParticipationType.TEAM);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(feedService.getFollowingActivityFeed(any(), any(), any())).thenReturn(gameWindow);
        when(gameGraphQLDtoFactory.create(eq(game))).thenReturn(dto);

        graphQlTester
                .document("""
                        query {
                          followingActivityFeed(first: 10) {
                            edges {
                              cursor
                              node {
                                id
                                sportType
                                gameStatus
                              }
                            }
                            pageInfo {
                              hasNextPage
                              hasPreviousPage
                            }
                          }
                        }
                        """)
                .execute()
                .path("followingActivityFeed.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("followingActivityFeed.edges[0].node.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("followingActivityFeed.edges[0].node.gameStatus")
                .entity(String.class)
                .isEqualTo("SCHEDULED")
                .path("followingActivityFeed.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("followingActivityFeed.pageInfo.hasPreviousPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void feedDtos_areMarked() {
        setAuthentication(TestConstants.principal(1L));
        Game first = new Game();
        first.setId(10L);
        Game second = new Game();
        second.setId(11L);
        GameGraphQLDto firstDto = new GameGraphQLDto();
        firstDto.setId(10L);
        GameGraphQLDto secondDto = new GameGraphQLDto();
        secondDto.setId(11L);
        when(feedService.getFollowingActivityFeed(any(), any(), any()))
                .thenReturn(Window.from(List.of(first, second), ScrollPosition::offset, false));
        when(gameGraphQLDtoFactory.create(first)).thenReturn(firstDto);
        when(gameGraphQLDtoFactory.create(second)).thenReturn(secondDto);

        graphQlTester
                .document("query { followingActivityFeed(first: 10) { edges { node { id } } } }")
                .execute()
                .path("followingActivityFeed.edges[*].node.id")
                .entityList(String.class)
                .containsExactly("10", "11");

        assertThat(firstDto.isLinkAuthorized()).isTrue();
        assertThat(secondDto.isLinkAuthorized()).isTrue();
    }

    @Test
    void followingActivityFeed_passesTheBlockContext() {
        setAuthentication(TestConstants.principal(1L));
        stubBlockedUser(1L, 99L);
        when(feedService.getFollowingActivityFeed(any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));

        graphQlTester
                .document("""
                        query {
                          followingActivityFeed(first: 10) { edges { node { id } } }
                        }
                        """)
                .execute()
                .path("followingActivityFeed.edges")
                .entityList(Object.class)
                .hasSize(0);

        verify(feedService)
                .getFollowingActivityFeed(any(), any(), argThat(context -> context != null && context.isBlocked(99L)));
    }
}
