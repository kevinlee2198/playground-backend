package com.wilton.playground.statistic.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.statistic.domain.StatSheets;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import graphql.schema.GraphQLEnumType;
import graphql.schema.GraphQLEnumValueDefinition;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.execution.GraphQlSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.ReflectionUtils;

@GraphQlTest({
    BasketballStatsController.class,
    FootballOffensiveStatsController.class,
    FootballDefensiveStatsController.class,
    FootballSpecialTeamsStatsController.class,
    PickleballStatsController.class,
    SoccerStatsController.class,
    TennisStatsController.class,
    BaseballBattingStatsController.class,
    BaseballPitchingStatsController.class,
    BaseballFieldingStatsController.class,
    VolleyballStatsController.class
})
class StatsFilterValidationGraphQlTest extends AbstractGraphQlTest {

    @Autowired
    private GraphQlSource graphQlSource;

    @MockitoBean
    private StatisticService statisticService;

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
        doReturn(Window.from(List.of(), ScrollPosition::offset, false))
                .when(statisticService)
                .getStats(any(), any(), any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void twentyOneTokens_isBadRequest_serviceNotCalled(StatCategory category) {
        GraphQlTester.Response response = request(category, tokensOf22(21));

        response.errors()
                .expect(error -> error.getErrorType() == ErrorType.BAD_REQUEST)
                .verify();
        verifyNoInteractions(gameService, statisticService);
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void aTwentyThreeCharacterToken_isBadRequest(StatCategory category) {
        GraphQlTester.Response response = request(category, List.of("a".repeat(23)));

        response.errors()
                .expect(error -> error.getErrorType() == ErrorType.BAD_REQUEST)
                .verify();
        verifyNoInteractions(gameService, statisticService);
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void twentyTokensOf22_reachTheService(StatCategory category) {
        request(category, tokensOf22(20))
                .errors()
                .verify()
                .path(queryOf(category) + ".edges")
                .entityList(Object.class)
                .hasSize(0);

        verify(gameService).findLinkedGameIds(argThat(tokens -> tokens.size() == 20));
        verify(statisticService).getStats(eq(category), any(), any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void emptyTokenList_opensNoLookup_grantsNothing(StatCategory category) {
        request(category, List.of())
                .errors()
                .verify()
                .path(queryOf(category) + ".edges")
                .entityList(Object.class)
                .hasSize(0);

        verifyNoInteractions(gameService);
        verify(statisticService).getStats(eq(category), any(), any(), any(), any(), any(), eq(Set.of()));
    }

    static Stream<Arguments> queriesWithoutGameOrUserIds() {
        return Arrays.stream(StatCategory.values())
                .flatMap(category -> Stream.of("{}", "{ gameIds: [], userIds: [] }", "{ gameIds: null, userIds: [] }")
                        .map(filter -> Arguments.of(category, filter)));
    }

    @ParameterizedTest
    @MethodSource("queriesWithoutGameOrUserIds")
    void neitherGameIdsNorUserIds_isBadRequest_serviceNotCalled(StatCategory category, String filter) {
        requestWithFilter(category, filter)
                .errors()
                .satisfy(errors -> assertThat(errors).singleElement().satisfies(error -> {
                    assertThat(error.getErrorType()).isEqualTo(ErrorType.BAD_REQUEST);
                    assertThat(error.getParsedPath()).containsExactly(queryOf(category));
                }));

        verifyNoInteractions(gameService, statisticService);
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    void userIdsAlone_reachTheService(StatCategory category) {
        requestWithFilter(category, "{ userIds: [1] }")
                .errors()
                .verify()
                .path(queryOf(category) + ".edges")
                .entityList(Object.class)
                .hasSize(0);

        verify(statisticService).getStats(eq(category), any(), eq(Set.of(1L)), any(), any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(StatCategory.class)
    @Tag("conventions")
    void everyOrder_readsByThePropertyItNames(StatCategory category) {
        Class<?> entity = StatSheets.entityOf(category);
        GraphQLEnumType orders = graphQlSource.schema().getTypeAs(entity.getSimpleName() + "SortField");

        assertThat(orders.getValues())
                .extracting(GraphQLEnumValueDefinition::getName)
                .allSatisfy(order -> {
                    graphQlTester
                            .document("""
                            query {
                              %s(input: { gameIds: [1] }, sort: [{ field: %s, direction: DESC }], first: 10) {
                                edges { node { id } }
                              }
                            }
                            """.formatted(queryOf(category), order))
                            .execute()
                            .errors()
                            .verify();

                    ArgumentCaptor<Scrollable> read = ArgumentCaptor.captor();
                    verify(statisticService, atLeastOnce())
                            .getStats(eq(category), any(), any(), read.capture(), any(), any(), any());
                    Sort.Order first = read.getValue().sort().iterator().next();
                    assertThat(first.getDirection())
                            .as("Pass the sort of %s on to readStats", queryOf(category))
                            .isEqualTo(Sort.Direction.DESC);
                    assertThat(first.getProperty().replaceFirst("Thirds$", ""))
                            .as("Let %s of %s name the property it stands for", order, orders.getName())
                            .isEqualToIgnoringCase(order.replace("_", ""));
                    assertThat(ReflectionUtils.findField(entity, first.getProperty()))
                            .as(
                                    "Let %s of %s name a property of %s; %s is none",
                                    order, orders.getName(), entity.getSimpleName(), first.getProperty())
                            .isNotNull();
                });
    }

    private GraphQlTester.Response requestWithFilter(StatCategory category, String filter) {
        return graphQlTester.document("""
                        query {
                          %s(input: %s, first: 10) {
                            edges { node { id } }
                          }
                        }
                        """.formatted(queryOf(category), filter)).execute();
    }

    private GraphQlTester.Response request(StatCategory category, List<String> tokens) {
        return graphQlTester
                .document("""
                        query($tokens: [String!]) {
                          %s(input: { gameIds: [1], shareTokens: $tokens }, first: 10) {
                            edges { node { id } }
                          }
                        }
                        """.formatted(queryOf(category)))
                .variable("tokens", tokens)
                .execute();
    }

    private static String queryOf(StatCategory category) {
        return category.fieldName() + "Stats";
    }

    private static List<String> tokensOf22(int count) {
        return IntStream.range(0, count).mapToObj("%022d"::formatted).toList();
    }
}
