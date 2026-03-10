package com.wilton.playground.core.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.SportType.SportSubtype;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.FriendsActivityFeedService;
import com.wilton.playground.core.service.GameMetadataService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(FeedController.class)
class FeedControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private FriendsActivityFeedService feedService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private ConversionService conversionService;

    @BeforeEach
    void setUp() {
        setAuthentication(createPrincipal("user-1"));
    }

    // =========================================================================
    // Query: friendsActivityFeed
    // =========================================================================

    @Test
    void friendsActivityFeed_returnsGames() {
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
        dto.setSportSubtype(SportSubtype.FIVE_ON_FIVE);

        Window<Game> gameWindow = Window.from(List.of(game), ScrollPosition::offset, false);

        when(feedService.getFriendsActivityFeed(any(), any())).thenReturn(gameWindow);
        when(conversionService.convert(eq(game), eq(GameGraphQLDto.class))).thenReturn(dto);
        when(gameMetadataService.getSubtype(eq(game))).thenReturn(SportSubtype.FIVE_ON_FIVE);

        graphQlTester
                .document(
                        """
                        query {
                          friendsActivityFeed(first: 10) {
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
                .path("friendsActivityFeed.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("friendsActivityFeed.edges[0].node.sportType")
                .entity(String.class)
                .isEqualTo("BASKETBALL")
                .path("friendsActivityFeed.edges[0].node.gameStatus")
                .entity(String.class)
                .isEqualTo("SCHEDULED")
                .path("friendsActivityFeed.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("friendsActivityFeed.pageInfo.hasPreviousPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }
}
