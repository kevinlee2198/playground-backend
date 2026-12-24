package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InputViolation;
import com.wilton.playground.common.exception.InputViolationsException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.ViolationCode;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.controller.dto.BasketballStatsGraphQLDto;
import com.wilton.playground.statistic.controller.dto.SaveStatsInputGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatIncrementGraphQLDto;
import com.wilton.playground.statistic.controller.dto.StatsChangeGraphQLDto;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.dto.RefusedStatChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatsSaveResult;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.security.access.AccessDeniedException;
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
        var principal = TestConstants.principal(4L);
        setAuthentication(principal);

        BasketballStats stats1 = new BasketballStats();
        stats1.setId(20L);

        BasketballStats stats2 = new BasketballStats();
        stats2.setId(21L);

        BasketballStatsGraphQLDto dto1 = new BasketballStatsGraphQLDto();
        dto1.setId(20L);
        dto1.setPoints(15);

        BasketballStatsGraphQLDto dto2 = new BasketballStatsGraphQLDto();
        dto2.setId(21L);
        dto2.setPoints(30);

        UUID requestId = UUID.randomUUID();
        StatsSaveRequest request = new StatsSaveRequest(1L, requestId, List.of());
        ArgumentCaptor<SaveStatsInputGraphQLDto> input = ArgumentCaptor.captor();
        when(conversionService.convert(input.capture(), eq(StatsSaveRequest.class)))
                .thenReturn(request);
        when(basketballStatsService.saveStats(eq(request), eq(principal), any()))
                .thenReturn(new StatsSaveResult<>(
                        List.of(stats1, stats2), List.of(new RefusedStatChange(2L, "personalFouls"))));
        when(conversionService.convert(stats1, BasketballStatsGraphQLDto.class)).thenReturn(dto1);
        when(conversionService.convert(stats2, BasketballStatsGraphQLDto.class)).thenReturn(dto2);

        GraphQlTester.Response response =
                graphQlTester.document("""
                        mutation {
                          saveBasketballStats(input: {
                            gameId: 1
                            requestId: "%s"
                            stats: [
                              { userId: 1, set: { twoPointersMade: 5, assists: null } }
                              {
                                userId: 2
                                set: { personalFouls: 4 }
                                expect: { personalFouls: null }
                                increments: [{ field: TWO_POINTERS_MADE, by: -1 }]
                              }
                            ]
                          }) {
                            ... on SaveBasketballStatsResponse {
                              stats {
                                id
                                points
                              }
                              refused { userId field }
                            }
                          }
                        }
                        """.formatted(requestId)).execute();

        Map<String, Object> cleared = new HashMap<>();
        cleared.put("twoPointersMade", 5);
        cleared.put("assists", null);
        assertThat(input.getValue())
                .isEqualTo(new SaveStatsInputGraphQLDto(
                        1L,
                        requestId,
                        List.of(
                                new StatsChangeGraphQLDto(1L, cleared, null, null),
                                new StatsChangeGraphQLDto(
                                        2L,
                                        Map.of("personalFouls", 4),
                                        List.of(new StatIncrementGraphQLDto("TWO_POINTERS_MADE", -1)),
                                        Collections.singletonMap("personalFouls", null)))));
        response.path("saveBasketballStats.refused")
                .entityList(Object.class)
                .containsExactly(Map.of("userId", "2", "field", "personalFouls"));
        response.path("saveBasketballStats.stats[0].id")
                .entity(String.class)
                .isEqualTo("20")
                .path("saveBasketballStats.stats[0].points")
                .entity(Integer.class)
                .isEqualTo(15)
                .path("saveBasketballStats.stats[1].id")
                .entity(String.class)
                .isEqualTo("21")
                .path("saveBasketballStats.stats[1].points")
                .entity(Integer.class)
                .isEqualTo(30);
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
                arguments(
                        new ResourceNotFoundException("game", "id", 99L),
                        Map.of(
                                "__typename",
                                "NotFoundError",
                                "message",
                                "Not found, or not visible to the caller.",
                                "notFound",
                                "GAME",
                                "ids",
                                List.of("99"))),
                arguments(
                        new AccessDeniedException("Access Denied"),
                        Map.of(
                                "__typename",
                                "NotAllowedError",
                                "message",
                                "The caller may not do this.",
                                "reason",
                                "ROLE_REQUIRED")),
                arguments(
                        new GameReadOnlyException(99L),
                        Map.of(
                                "__typename",
                                "ReadOnlyError",
                                "message",
                                "Read-only: the target, or something it belongs to, is archived or closed.",
                                "readOnly",
                                "GAME")),
                arguments(
                        new InputViolationsException(List.of(InputViolation.between(
                                List.of("stats", "0", "set", "assists"), ViolationCode.OUT_OF_RANGE, 0, 999))),
                        Map.of(
                                "__typename",
                                "InputViolationsError",
                                "message",
                                "The input breaks one or more rules. Nothing was saved.",
                                "violations",
                                List.of(Map.of(
                                        "path",
                                        List.of("stats", "0", "set", "assists"),
                                        "code",
                                        "OUT_OF_RANGE",
                                        "min",
                                        0.0,
                                        "max",
                                        999.0)))));
    }

    @ParameterizedTest
    @MethodSource("refusals")
    void saveBasketballStats_answersARefusalWithItsUnionMember(RuntimeException refusal, Map<String, Object> answer) {
        setAuthentication(TestConstants.principal(5L));
        when(basketballStatsService.saveStats(any(), any(), any())).thenThrow(refusal);

        graphQlTester
                .document("""
                        mutation {
                          saveBasketballStats(input: {
                            gameId: 99, requestId: "%s", stats: [{ userId: 1, set: { assists: 5 } }]
                          }) {
                            __typename
                            ... on Error { message }
                            ... on NotFoundError { notFound: subject ids }
                            ... on NotAllowedError { reason }
                            ... on ReadOnlyError { readOnly: subject }
                            ... on InputViolationsError { violations { path code min max } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("saveBasketballStats")
                .entity(Object.class)
                .isEqualTo(answer);
    }
}
