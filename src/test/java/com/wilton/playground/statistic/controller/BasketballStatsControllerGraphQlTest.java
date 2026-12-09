package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.BasketballStatsGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.dto.BasketballStatsSaveRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(BasketballStatsController.class)
class BasketballStatsControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private BasketballStatsService basketballStatsService;

    @MockitoBean
    private PlaygroundUserRepository playgroundUserRepository;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private ConversionService conversionService;

    @Test
    void basketballStats_returnsPaginatedResults() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        BasketballStats stats = new BasketballStats();
        stats.setId(1L);
        stats.setPoints(25);
        stats.setAssists(5);
        stats.setTotalRebounds(10);

        BasketballStatsGraphQLDto dto = new BasketballStatsGraphQLDto();
        dto.setId(1L);
        dto.setGameId(1L);
        dto.setPoints(25);
        dto.setAssists(5);
        dto.setTotalRebounds(10);

        Window<BasketballStats> window = Window.from(List.of(stats), ScrollPosition::offset, false);

        when(basketballStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(window);
        when(conversionService.convert(stats, BasketballStatsGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document("""
                        query {
                          basketballStats(
                            input: { gameIds: [1] }
                            sort: [{ field: POINTS, direction: DESC }]
                            first: 10
                          ) {
                            edges {
                              node {
                                id
                                points
                                assists
                                totalRebounds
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
                .path("basketballStats.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("basketballStats.edges[0].node.points")
                .entity(Integer.class)
                .isEqualTo(25)
                .path("basketballStats.edges[0].node.assists")
                .entity(Integer.class)
                .isEqualTo(5)
                .path("basketballStats.edges[0].node.totalRebounds")
                .entity(Integer.class)
                .isEqualTo(10)
                .path("basketballStats.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void basketballStats_passesTheResolvedGrant_andMarksGrantedRows() {
        setAuthentication(TestConstants.principal(1L));
        BasketballStats linkedStats = new BasketballStats();
        linkedStats.setId(1L);
        BasketballStats ownStats = new BasketballStats();
        ownStats.setId(2L);
        BasketballStatsGraphQLDto linkedDto = statDto(1L, 7L);
        BasketballStatsGraphQLDto ownDto = statDto(2L, 8L);
        Game linkedGame = new Game();
        linkedGame.setId(7L);
        Game ownGame = new Game();
        ownGame.setId(8L);
        GameGraphQLDto linkedGameDto = new GameGraphQLDto();
        linkedGameDto.setId(7L);
        GameGraphQLDto ownGameDto = new GameGraphQLDto();
        ownGameDto.setId(8L);

        when(gameService.findLinkedGameIds(Set.of("token-a", "token-b"))).thenReturn(Set.of(7L));
        when(basketballStatsService.getStats(any(), any(), any(), any(), any(), eq(Set.of(7L))))
                .thenReturn(Window.from(List.of(linkedStats, ownStats), ScrollPosition::offset, false));
        when(conversionService.convert(linkedStats, BasketballStatsGraphQLDto.class))
                .thenReturn(linkedDto);
        when(conversionService.convert(ownStats, BasketballStatsGraphQLDto.class))
                .thenReturn(ownDto);
        when(gameService.getGames(eq(Set.of(7L, 8L)), any(), any(), any(), eq(Set.of(7L))))
                .thenReturn(Window.from(List.of(linkedGame, ownGame), ScrollPosition::offset, false));
        when(gameGraphQLDtoFactory.createMap(List.of(linkedGame, ownGame)))
                .thenReturn(Map.of(7L, linkedGameDto, 8L, ownGameDto));

        graphQlTester
                .document("""
                        query {
                          basketballStats(input: { gameIds: [7, 8], shareTokens: ["token-a", "token-b"] }, first: 10) {
                            edges { node { id game { id } } }
                          }
                        }
                        """)
                .execute()
                .path("basketballStats.edges[*].node.game.id")
                .entityList(String.class)
                .containsExactly("7", "8");

        assertThat(linkedDto.isLinkGranted()).isTrue();
        assertThat(ownDto.isLinkGranted()).isFalse();
        assertThat(linkedGameDto.isLinkAuthorized()).isTrue();
        assertThat(ownGameDto.isLinkAuthorized()).isFalse();
    }

    private static BasketballStatsGraphQLDto statDto(Long id, Long gameId) {
        BasketballStatsGraphQLDto dto = new BasketballStatsGraphQLDto();
        dto.setId(id);
        dto.setGameId(gameId);
        return dto;
    }

    @Test
    void saveBasketballStats_returnsResponse() {
        var principal = TestConstants.principal(2L);
        setAuthentication(principal);

        BasketballStats stats = new BasketballStats();
        stats.setId(10L);
        stats.setPoints(25);

        BasketballStatsGraphQLDto dto = new BasketballStatsGraphQLDto();
        dto.setId(10L);
        dto.setPoints(25);

        when(conversionService.convert(any(), eq(BasketballStatsSaveRequest.class)))
                .thenReturn(null);
        when(basketballStatsService.saveStats(any(), eq(principal), any())).thenReturn(stats);
        when(conversionService.convert(stats, BasketballStatsGraphQLDto.class)).thenReturn(dto);

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStats(input: {
                            gameId: 1
                            userId: 1
                            twoPointersMade: 5
                            twoPointersAttempted: 10
                            threePointersMade: 3
                            threePointersAttempted: 8
                            freeThrowsMade: 4
                            freeThrowsAttempted: 5
                            offensiveRebounds: 3
                            defensiveRebounds: 7
                            assists: 5
                            steals: 2
                            blocks: 1
                            turnovers: 3
                            personalFouls: 2
                          }) {
                            ... on SaveBasketballStatsResponse {
                              basketballStats {
                                id
                                points
                              }
                            }
                            ... on GameNotFoundError {
                              message
                            }
                            ... on InvalidSportTypeError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballStats.basketballStats.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("saveBasketballStats.basketballStats.points")
                .entity(Integer.class)
                .isEqualTo(25);
    }

    @Test
    void saveBasketballStats_returnsGameNotFoundError() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(BasketballStatsSaveRequest.class)))
                .thenReturn(null);
        when(basketballStatsService.saveStats(any(), eq(principal), any()))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStats(input: {
                            gameId: 99
                            userId: 1
                          }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballStats.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("saveBasketballStats.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void saveBasketballStats_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(3L);
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(BasketballStatsSaveRequest.class)))
                .thenReturn(null);
        when(basketballStatsService.saveStats(any(), eq(principal), any())).thenThrow(new GameReadOnlyException(1L));

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStats(input: { gameId: 1, userId: 1, assists: 5 }) {
                            __typename
                            ... on GameReadOnlyError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballStats.__typename")
                .entity(String.class)
                .isEqualTo("GameReadOnlyError")
                .path("saveBasketballStats.message")
                .entity(String.class)
                .isEqualTo("Game 1 is read-only: its league or group is archived")
                .path("saveBasketballStats.gameId")
                .entity(String.class)
                .isEqualTo("1");
    }

    @Test
    void saveBasketballStatsBulk_returnsResponse() {
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);

        BasketballStats stats1 = new BasketballStats();
        stats1.setId(20L);
        stats1.setPoints(15);

        BasketballStats stats2 = new BasketballStats();
        stats2.setId(21L);
        stats2.setPoints(30);

        BasketballStatsGraphQLDto dto1 = new BasketballStatsGraphQLDto();
        dto1.setId(20L);
        dto1.setPoints(15);

        BasketballStatsGraphQLDto dto2 = new BasketballStatsGraphQLDto();
        dto2.setId(21L);
        dto2.setPoints(30);

        BasketballStatsSaveRequest saveRequest =
                BasketballStatsSaveRequest.builder().userId(1L).build();
        when(conversionService.convert(any(), eq(BasketballStatsSaveRequest.class)))
                .thenReturn(saveRequest);
        when(basketballStatsService.saveStatsBulk(any(), eq(principal), any())).thenReturn(List.of(stats1, stats2));
        when(conversionService.convert(stats1, BasketballStatsGraphQLDto.class)).thenReturn(dto1);
        when(conversionService.convert(stats2, BasketballStatsGraphQLDto.class)).thenReturn(dto2);

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStatsBulk(input: {
                            gameId: 1
                            stats: [
                              { userId: 1, twoPointersMade: 5, assists: 5 }
                              { userId: 2, twoPointersMade: 10, assists: 3 }
                            ]
                          }) {
                            ... on SaveBasketballStatsBulkResponse {
                              stats {
                                id
                                points
                              }
                            }
                            ... on GameNotFoundError {
                              message
                            }
                            ... on InvalidSportTypeError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballStatsBulk.stats[0].id")
                .entity(String.class)
                .isEqualTo("20")
                .path("saveBasketballStatsBulk.stats[0].points")
                .entity(Integer.class)
                .isEqualTo(15)
                .path("saveBasketballStatsBulk.stats[1].id")
                .entity(String.class)
                .isEqualTo("21")
                .path("saveBasketballStatsBulk.stats[1].points")
                .entity(Integer.class)
                .isEqualTo(30);
    }

    @Test
    void saveBasketballStatsBulk_returnsGameNotFoundError() {
        var principal = TestConstants.principal(5L);
        setAuthentication(principal);

        BasketballStatsSaveRequest saveRequest =
                BasketballStatsSaveRequest.builder().userId(1L).build();
        when(conversionService.convert(any(), eq(BasketballStatsSaveRequest.class)))
                .thenReturn(saveRequest);
        when(basketballStatsService.saveStatsBulk(any(), eq(principal), any()))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStatsBulk(input: {
                            gameId: 99
                            stats: [
                              { userId: 1 }
                            ]
                          }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballStatsBulk.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("saveBasketballStatsBulk.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    @Test
    void saveBasketballStatsBulk_readOnly_returnsGameReadOnlyError() {
        var principal = TestConstants.principal(5L);
        setAuthentication(principal);

        BasketballStatsSaveRequest saveRequest =
                BasketballStatsSaveRequest.builder().userId(1L).build();
        when(conversionService.convert(any(), eq(BasketballStatsSaveRequest.class)))
                .thenReturn(saveRequest);
        when(basketballStatsService.saveStatsBulk(any(), eq(principal), any()))
                .thenThrow(new GameReadOnlyException(1L));

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStatsBulk(input: { gameId: 1, stats: [{ userId: 1, assists: 5 }] }) {
                            __typename
                            ... on GameReadOnlyError { message gameId }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballStatsBulk.__typename")
                .entity(String.class)
                .isEqualTo("GameReadOnlyError")
                .path("saveBasketballStatsBulk.message")
                .entity(String.class)
                .isEqualTo("Game 1 is read-only: its league or group is archived")
                .path("saveBasketballStatsBulk.gameId")
                .entity(String.class)
                .isEqualTo("1");
    }
}
