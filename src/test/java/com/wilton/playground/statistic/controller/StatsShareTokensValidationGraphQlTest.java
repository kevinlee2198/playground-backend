package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.service.BaseballBattingStatsService;
import com.wilton.playground.statistic.service.BaseballFieldingStatsService;
import com.wilton.playground.statistic.service.BaseballPitchingStatsService;
import com.wilton.playground.statistic.service.BasketballStatsService;
import com.wilton.playground.statistic.service.FootballDefensiveStatsService;
import com.wilton.playground.statistic.service.FootballOffensiveStatsService;
import com.wilton.playground.statistic.service.FootballSpecialTeamsStatsService;
import com.wilton.playground.statistic.service.PickleballStatsService;
import com.wilton.playground.statistic.service.TennisStatsService;
import com.wilton.playground.statistic.service.VolleyballStatsService;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest({
    BasketballStatsController.class,
    FootballOffensiveStatsController.class,
    FootballDefensiveStatsController.class,
    FootballSpecialTeamsStatsController.class,
    PickleballStatsController.class,
    TennisStatsController.class,
    BaseballBattingStatsController.class,
    BaseballPitchingStatsController.class,
    BaseballFieldingStatsController.class,
    VolleyballStatsController.class
})
class StatsShareTokensValidationGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private BasketballStatsService basketballStatsService;

    @MockitoBean
    private FootballOffensiveStatsService footballOffensiveStatsService;

    @MockitoBean
    private FootballDefensiveStatsService footballDefensiveStatsService;

    @MockitoBean
    private FootballSpecialTeamsStatsService footballSpecialTeamsStatsService;

    @MockitoBean
    private PickleballStatsService pickleballStatsService;

    @MockitoBean
    private TennisStatsService tennisStatsService;

    @MockitoBean
    private BaseballBattingStatsService baseballBattingStatsService;

    @MockitoBean
    private BaseballPitchingStatsService baseballPitchingStatsService;

    @MockitoBean
    private BaseballFieldingStatsService baseballFieldingStatsService;

    @MockitoBean
    private VolleyballStatsService volleyballStatsService;

    @MockitoBean
    private PlaygroundUserRepository playgroundUserRepository;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private ConversionService conversionService;

    @BeforeEach
    void stubEmptyStats() {
        setAuthentication(TestConstants.principal(1L));
        when(basketballStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(footballOffensiveStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(footballDefensiveStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(footballSpecialTeamsStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(pickleballStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(tennisStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(baseballBattingStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(baseballPitchingStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(baseballFieldingStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(volleyballStatsService.getStats(any(), any(), any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
    }

    static List<String> statsQueries() {
        return List.of(
                "basketballStats",
                "footballOffensiveStats",
                "footballDefensiveStats",
                "footballSpecialTeamsStats",
                "pickleballStats",
                "tennisStats",
                "baseballBattingStats",
                "baseballPitchingStats",
                "baseballFieldingStats",
                "volleyballStats");
    }

    @ParameterizedTest
    @MethodSource("statsQueries")
    void twentyOneTokens_isBadRequest_serviceNotCalled(String query) {
        GraphQlTester.Response response = request(query, tokensOf22(21));

        response.errors()
                .expect(error -> error.getErrorType() == ErrorType.BAD_REQUEST)
                .verify();
        verifyNoInteractions(gameService);
        assertThat(mockingDetails(services().get(query)).getInvocations()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("statsQueries")
    void aTwentyThreeCharacterToken_isBadRequest(String query) {
        GraphQlTester.Response response = request(query, List.of("a".repeat(23)));

        response.errors()
                .expect(error -> error.getErrorType() == ErrorType.BAD_REQUEST)
                .verify();
        verifyNoInteractions(gameService);
        assertThat(mockingDetails(services().get(query)).getInvocations()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("statsQueries")
    void twentyTokensOf22_reachTheService(String query) {
        request(query, tokensOf22(20))
                .errors()
                .verify()
                .path(query + ".edges")
                .entityList(Object.class)
                .hasSize(0);

        verify(gameService).findLinkedGameIds(argThat(tokens -> tokens.size() == 20));
        assertThat(mockingDetails(services().get(query)).getInvocations()).hasSize(1);
    }

    @ParameterizedTest
    @MethodSource("statsQueries")
    void emptyTokenList_opensNoLookup_grantsNothing(String query) {
        request(query, List.of())
                .errors()
                .verify()
                .path(query + ".edges")
                .entityList(Object.class)
                .hasSize(0);

        verifyNoInteractions(gameService);
        assertThat(mockingDetails(services().get(query)).getInvocations())
                .singleElement()
                .satisfies(
                        invocation -> assertThat(invocation.getArguments()[5]).isEqualTo(Set.of()));
    }

    static Stream<Arguments> queriesWithoutGameOrUserIds() {
        return statsQueries().stream()
                .flatMap(query -> Stream.of("{}", "{ gameIds: [], userIds: [] }", "{ gameIds: null, userIds: [] }")
                        .map(filter -> Arguments.of(query, filter)));
    }

    @ParameterizedTest
    @MethodSource("queriesWithoutGameOrUserIds")
    void neitherGameIdsNorUserIds_isBadRequestWithMessage_serviceNotCalled(String query, String filter) {
        requestWithFilter(query, filter)
                .errors()
                .satisfy(errors -> assertThat(errors).singleElement().satisfies(error -> {
                    assertThat(error.getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
                    assertThat(error.getMessage()).isEqualTo("At least one of gameIds or userIds must be provided");
                    assertThat(error.getParsedPath()).containsExactly(query);
                }));

        verifyNoInteractions(gameService);
        assertThat(mockingDetails(services().get(query)).getInvocations()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("statsQueries")
    void userIdsAlone_reachTheService(String query) {
        requestWithFilter(query, "{ userIds: [1] }")
                .errors()
                .verify()
                .path(query + ".edges")
                .entityList(Object.class)
                .hasSize(0);

        assertThat(mockingDetails(services().get(query)).getInvocations()).hasSize(1);
    }

    private GraphQlTester.Response requestWithFilter(String query, String filter) {
        return graphQlTester.document("""
                        query {
                          %s(input: %s, first: 10) {
                            edges { node { id } }
                          }
                        }
                        """.formatted(query, filter)).execute();
    }

    private GraphQlTester.Response request(String query, List<String> tokens) {
        return graphQlTester
                .document("""
                        query($tokens: [String!]) {
                          %s(input: { gameIds: [1], shareTokens: $tokens }, first: 10) {
                            edges { node { id } }
                          }
                        }
                        """.formatted(query))
                .variable("tokens", tokens)
                .execute();
    }

    private static List<String> tokensOf22(int count) {
        return IntStream.range(0, count).mapToObj("%022d"::formatted).toList();
    }

    private Map<String, Object> services() {
        return Map.of(
                "basketballStats", basketballStatsService,
                "footballOffensiveStats", footballOffensiveStatsService,
                "footballDefensiveStats", footballDefensiveStatsService,
                "footballSpecialTeamsStats", footballSpecialTeamsStatsService,
                "pickleballStats", pickleballStatsService,
                "tennisStats", tennisStatsService,
                "baseballBattingStats", baseballBattingStatsService,
                "baseballPitchingStats", baseballPitchingStatsService,
                "baseballFieldingStats", baseballFieldingStatsService,
                "volleyballStats", volleyballStatsService);
    }
}
