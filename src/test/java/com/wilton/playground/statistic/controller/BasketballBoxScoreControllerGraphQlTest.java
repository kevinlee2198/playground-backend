package com.wilton.playground.statistic.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.statistic.controller.dto.BasketballBoxScoreGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.user.service.BlockedUserContext;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(BasketballBoxScoreController.class)
class BasketballBoxScoreControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private BasketballBoxScoreService basketballBoxScoreService;

    @MockitoBean
    private PlayerService playerService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private BlockedUserContext blockedUserContext;

    // =========================================================================
    // Query: basketballBoxScores
    // =========================================================================

    @Test
    void basketballBoxScores_returnsPaginatedResults() {
        var principal = createPrincipal("user-1");
        setAuthentication(principal);

        BasketballBoxScore boxScore = new BasketballBoxScore();
        boxScore.setId(1L);
        boxScore.setPoints(25);
        boxScore.setAssists(5);
        boxScore.setTotalRebounds(10);

        BasketballBoxScoreGraphQLDto dto = new BasketballBoxScoreGraphQLDto();
        dto.setId(1L);
        dto.setPoints(25);
        dto.setAssists(5);
        dto.setTotalRebounds(10);

        Window<BasketballBoxScore> window = Window.from(List.of(boxScore), ScrollPosition::offset, false);

        when(basketballBoxScoreService.getBoxScores(any(), any(), any(), any())).thenReturn(window);
        when(conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class))
                .thenReturn(dto);

        graphQlTester
                .document(
                        """
                        query {
                          basketballBoxScores(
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
                .path("basketballBoxScores.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("basketballBoxScores.edges[0].node.points")
                .entity(Integer.class)
                .isEqualTo(25)
                .path("basketballBoxScores.edges[0].node.assists")
                .entity(Integer.class)
                .isEqualTo(5)
                .path("basketballBoxScores.edges[0].node.totalRebounds")
                .entity(Integer.class)
                .isEqualTo(10)
                .path("basketballBoxScores.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    // =========================================================================
    // Mutation: saveBasketballBoxScore
    // =========================================================================

    @Test
    void saveBasketballBoxScore_returnsResponse() {
        var principal = createPrincipal("user-2");
        setAuthentication(principal);

        BasketballBoxScore boxScore = new BasketballBoxScore();
        boxScore.setId(10L);
        boxScore.setPoints(25);

        BasketballBoxScoreGraphQLDto dto = new BasketballBoxScoreGraphQLDto();
        dto.setId(10L);
        dto.setPoints(25);

        when(conversionService.convert(any(), eq(BasketballBoxScoreSaveRequest.class)))
                .thenReturn(null);
        when(basketballBoxScoreService.saveBoxScore(any(), eq(principal))).thenReturn(boxScore);
        when(conversionService.convert(boxScore, BasketballBoxScoreGraphQLDto.class))
                .thenReturn(dto);

        graphQlTester
                .document(
                        """
                        mutation {
                          saveBasketballBoxScore(input: {
                            gameId: 1
                            playerId: 1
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
                            ... on SaveBasketballBoxScoreResponse {
                              basketballBoxScore {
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
                .path("saveBasketballBoxScore.basketballBoxScore.id")
                .entity(String.class)
                .isEqualTo("10")
                .path("saveBasketballBoxScore.basketballBoxScore.points")
                .entity(Integer.class)
                .isEqualTo(25);
    }

    @Test
    void saveBasketballBoxScore_returnsGameNotFoundError() {
        var principal = createPrincipal("user-3");
        setAuthentication(principal);

        when(conversionService.convert(any(), eq(BasketballBoxScoreSaveRequest.class)))
                .thenReturn(null);
        when(basketballBoxScoreService.saveBoxScore(any(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document(
                        """
                        mutation {
                          saveBasketballBoxScore(input: {
                            gameId: 99
                            playerId: 1
                          }) {
                            ... on GameNotFoundError {
                              message
                              gameId
                            }
                          }
                        }
                        """)
                .execute()
                .path("saveBasketballBoxScore.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("saveBasketballBoxScore.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }

    // =========================================================================
    // Mutation: saveBasketballBoxScores
    // =========================================================================

    @Test
    void saveBasketballBoxScores_returnsResponse() {
        var principal = createPrincipal("user-4");
        setAuthentication(principal);

        BasketballBoxScore boxScore1 = new BasketballBoxScore();
        boxScore1.setId(20L);
        boxScore1.setPoints(15);

        BasketballBoxScore boxScore2 = new BasketballBoxScore();
        boxScore2.setId(21L);
        boxScore2.setPoints(30);

        BasketballBoxScoreGraphQLDto dto1 = new BasketballBoxScoreGraphQLDto();
        dto1.setId(20L);
        dto1.setPoints(15);

        BasketballBoxScoreGraphQLDto dto2 = new BasketballBoxScoreGraphQLDto();
        dto2.setId(21L);
        dto2.setPoints(30);

        BasketballBoxScoreSaveRequest saveRequest =
                BasketballBoxScoreSaveRequest.builder().playerId(1L).build();
        when(conversionService.convert(any(), eq(BasketballBoxScoreSaveRequest.class)))
                .thenReturn(saveRequest);
        when(basketballBoxScoreService.saveBoxScores(any(), eq(principal))).thenReturn(List.of(boxScore1, boxScore2));
        when(conversionService.convert(boxScore1, BasketballBoxScoreGraphQLDto.class))
                .thenReturn(dto1);
        when(conversionService.convert(boxScore2, BasketballBoxScoreGraphQLDto.class))
                .thenReturn(dto2);

        graphQlTester
                .document(
                        """
                        mutation {
                          saveBasketballBoxScores(input: {
                            gameId: 1
                            basketballBoxScores: [
                              { playerId: 1, twoPointersMade: 5, assists: 5 }
                              { playerId: 2, twoPointersMade: 10, assists: 3 }
                            ]
                          }) {
                            ... on SaveBasketballBoxScoresResponse {
                              basketballBoxScores {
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
                .path("saveBasketballBoxScores.basketballBoxScores[0].id")
                .entity(String.class)
                .isEqualTo("20")
                .path("saveBasketballBoxScores.basketballBoxScores[0].points")
                .entity(Integer.class)
                .isEqualTo(15)
                .path("saveBasketballBoxScores.basketballBoxScores[1].id")
                .entity(String.class)
                .isEqualTo("21")
                .path("saveBasketballBoxScores.basketballBoxScores[1].points")
                .entity(Integer.class)
                .isEqualTo(30);
    }

    @Test
    void saveBasketballBoxScores_returnsGameNotFoundError() {
        var principal = createPrincipal("user-5");
        setAuthentication(principal);

        BasketballBoxScoreSaveRequest saveRequest =
                BasketballBoxScoreSaveRequest.builder().playerId(1L).build();
        when(conversionService.convert(any(), eq(BasketballBoxScoreSaveRequest.class)))
                .thenReturn(saveRequest);
        when(basketballBoxScoreService.saveBoxScores(any(), eq(principal)))
                .thenThrow(new ResourceNotFoundException("game", "id", 99L));

        graphQlTester
                .document(
                        """
                        mutation {
                          saveBasketballBoxScores(input: {
                            gameId: 99
                            basketballBoxScores: [
                              { playerId: 1 }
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
                .path("saveBasketballBoxScores.message")
                .entity(String.class)
                .matches(msg -> msg.contains("game"))
                .path("saveBasketballBoxScores.gameId")
                .entity(String.class)
                .isEqualTo("99");
    }
}
