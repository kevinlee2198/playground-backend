package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.doThrow;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.statistic.service.GameStatsService;
import java.sql.SQLTransientConnectionException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@ExtendWith(OutputCaptureExtension.class)
class GameStatsFieldIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String FIVE_ON_FIVE = "format: FIVE_ON_FIVE";
    private static final String NINE_INNINGS = "innings: 9";
    private static final String ROW = "id version user { __typename ... on User { id } }";
    private static final String EVERY_CATEGORY = Arrays.stream(StatCategory.values())
            .map(category -> "%s { %s }".formatted(category.fieldName(), ROW))
            .collect(Collectors.joining(" ", "stats { ", " }"));
    private static final String SECRET = "987654321987";

    @MockitoSpyBean
    private GameStatsService gameStatsService;

    private Account owner;
    private Account viewer;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("gsf-owner");
        viewer = account("gsf-viewer");
        member = account("gsf-member");
    }

    @ParameterizedTest
    @MethodSource("com.wilton.playground.integration.StatsHiddenPlayersIntegrationTest#everyStatistic")
    void everyCategory_equalsTheListQuery_alsoOnAPrivateGame(
            StatsMutation statistic, String sport, String metadata, String values) {
        String gameId = startedGame(owner, sport, metadata, viewer, member);
        saveOwnStats(member, statistic, gameId, values);
        saveOwnStats(viewer, statistic, gameId, values);
        assertThat(mutationTypename(owner, "updateGame(input: { id: %s, visibility: PRIVATE })".formatted(gameId)))
                .isEqualTo("UpdateGameResponse");
        String selection = ROW + " game { id } " + values.substring(0, values.indexOf(':'));
        String category = StatCategory.valueOf(statistic.name()).fieldName();

        List<Map<String, Object>> rows =
                rowsIn(game(owner.tester(), gameId, "stats { %s { %s } }".formatted(category, selection)), category);

        assertThat(rows).extracting(this::playerOf).containsExactly("viewer", "member");
        assertThat(rows)
                .isEqualTo(owner.tester()
                        .document("query { %s(input: { gameIds: [%s] }, first: 10) { edges { node { %s } } } }"
                                .formatted(statistic.queryField(), gameId, selection))
                        .execute()
                        .path(statistic.queryField() + ".edges[*].node")
                        .entityList(MAP)
                        .get());
    }

    @Test
    void aGameWithoutRows_hasEmptyListsForItsSport_andNullForTheOthers() {
        String basketball = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer);
        String baseball = startedGame(owner, "baseball", NINE_INNINGS, viewer);

        assertThat(statsIn(game(owner.tester(), basketball, EVERY_CATEGORY)))
                .isEqualTo(emptyListsOf(StatCategory.BASKETBALL));
        assertThat(statsIn(game(owner.tester(), baseball, EVERY_CATEGORY)))
                .isEqualTo(emptyListsOf(
                        StatCategory.BASEBALL_BATTING, StatCategory.BASEBALL_PITCHING, StatCategory.BASEBALL_FIELDING));
    }

    @Test
    void rowOfTheOtherPersonOfABlock_isLeftOut() {
        String gameId = basketballGameWithRows();
        block(viewer, member);

        assertThat(playersOf(viewer.tester(), gameId)).containsExactly("viewer");
        assertThat(playersOf(member.tester(), gameId)).containsExactly("member");
        assertThat(playersOf(owner.tester(), gameId)).containsExactly("viewer", "member");
    }

    @Test
    void visitor_seesEveryRow() {
        String gameId = basketballGameWithRows();
        block(viewer, member);

        assertThat(playersOf(graphQlTester, gameId)).containsExactly("viewer", "member");
    }

    @Test
    void loggedGameByItsToken_hasItsRows_andTheirGame() {
        String gameId = logTennisSingles(owner, me(), guest("Dave"), true, GameVisibility.PUBLIC);
        saveOwnStats(owner, StatsMutation.TENNIS, gameId, "aces: 3");
        String token = tokenOf(owner, gameId);

        for (HttpGraphQlTester reader : List.of(viewer.tester(), graphQlTester)) {
            Map<String, Object> game = reader.document(
                            "query($id: ID!, $token: String) { game(id: $id, token: $token) { stats { tennis { aces game { id } } } } }")
                    .variable("id", gameId)
                    .variable("token", token)
                    .execute()
                    .path("game")
                    .entity(MAP)
                    .get();

            assertThat(rowsIn(game, "tennis")).containsExactly(Map.of("aces", 3, "game", Map.of("id", gameId)));
        }
    }

    @Test
    void aList_ofThreeGames_readsEachCategoryOnce() {
        for (int number = 0; number < 3; number++) {
            basketballGameWithRows();
        }

        Statements withoutStats = statementsOfTheList("", 3);
        Statements withStats = statementsOfTheList(EVERY_CATEGORY, 3);

        assertThat(readsPerCategory(withStats)).isEqualTo(Map.of(StatCategory.BASKETBALL, 1L));
        assertThat(withStats.count() - withoutStats.count())
                .as("the rows and their players, %s%nwithout statistics, %s", withStats, withoutStats)
                .isEqualTo(2);
    }

    @Test
    void aList_ofSeveralSports_readsTheCategoriesOfItsSportsOnce() {
        for (int number = 0; number < 2; number++) {
            basketballGameWithRows();
            String baseball = startedGame(owner, "baseball", NINE_INNINGS, viewer);
            saveOwnStats(viewer, StatsMutation.BASEBALL_BATTING, baseball, "hits: 2");
        }

        assertThat(readsPerCategory(statementsOfTheList(EVERY_CATEGORY, 4)))
                .isEqualTo(Map.of(
                        StatCategory.BASKETBALL, 1L,
                        StatCategory.BASEBALL_BATTING, 1L,
                        StatCategory.BASEBALL_PITCHING, 1L,
                        StatCategory.BASEBALL_FIELDING, 1L));
    }

    @Test
    void aList_givesEachGameItsOwnRows() {
        String viewersGame = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer);
        saveOwnStats(viewer, StatsMutation.BASKETBALL, viewersGame, "assists: 2");
        String membersGame = startedGame(owner, "basketball", FIVE_ON_FIVE, member);
        saveOwnStats(member, StatsMutation.BASKETBALL, membersGame, "assists: 3");

        List<Map<String, Object>> games = owner.tester()
                .document(
                        "query { games(input: { organizedByMe: true }, first: 10) { edges { node { id stats { basketball { %s } } } } } }"
                                .formatted(ROW))
                .execute()
                .path("games.edges[*].node")
                .entityList(MAP)
                .get();

        assertThat(games)
                .extracting(
                        game -> game.get("id"),
                        game -> rowsIn(game, "basketball").stream()
                                .map(this::playerOf)
                                .toList())
                .containsExactlyInAnyOrder(
                        tuple(viewersGame, List.of("viewer")), tuple(membersGame, List.of("member")));
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(
                        "UNAVAILABLE",
                        "Temporarily unavailable",
                        new DataAccessResourceFailureException(SECRET, new SQLTransientConnectionException(SECRET))),
                Arguments.of("INTERNAL_ERROR", "Something went wrong", new IllegalStateException(SECRET)));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void failedRead_leavesTheGameReadable(
            String classification, String message, RuntimeException failure, CapturedOutput output) {
        String gameId = basketballGameWithRows();
        doThrow(failure).when(gameStatsService).rowsOf(any(), anySet());

        Map<String, Object> body =
                body(owner, "query { game(id: %s) { id stats { basketball { id } } } }".formatted(gameId));

        Map<String, Object> game = map(map(body.get("data")).get("game"));
        assertThat(game).containsEntry("id", gameId).containsEntry("stats", null);
        assertThat((List<?>) body.get("errors")).singleElement().satisfies(error -> {
            assertThat(map(error)).containsEntry("message", message).containsEntry("path", List.of("game", "stats"));
            assertThat(map(map(error).get("extensions"))).containsEntry("classification", classification);
        });
        assertThat(body.toString()).doesNotContain(SECRET);
        assertThat(output).contains(failure.getClass().getSimpleName()).doesNotContain(SECRET);
    }

    private String basketballGameWithRows() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        saveOwnStats(viewer, StatsMutation.BASKETBALL, gameId, "assists: 2");
        saveOwnStats(member, StatsMutation.BASKETBALL, gameId, "assists: 3");
        return gameId;
    }

    private static Map<String, Object> game(HttpGraphQlTester reader, String gameId, String selection) {
        return reader.document("query { game(id: %s) { %s } }".formatted(gameId, selection))
                .execute()
                .path("game")
                .entity(MAP)
                .get();
    }

    private List<String> playersOf(HttpGraphQlTester reader, String gameId) {
        return rowsIn(game(reader, gameId, EVERY_CATEGORY), "basketball").stream()
                .map(this::playerOf)
                .toList();
    }

    private Statements statementsOfTheList(String selection, int games) {
        awaitEventPublicationsDrained();
        return StatementCounter.statementsOnEveryThread(() -> owner.tester()
                .document("query { games(input: { organizedByMe: true }, first: 10) { edges { node { id %s } } } }"
                        .formatted(selection))
                .execute()
                .path("games.edges[*].node.id")
                .entityList(String.class)
                .hasSize(games));
    }

    private static Map<StatCategory, Long> readsPerCategory(Statements statements) {
        return Arrays.stream(StatCategory.values())
                .flatMap(category -> statements.statements().stream()
                        .filter(statement -> statement
                                .sql()
                                .contains("from " + category.name().toLowerCase(Locale.ROOT) + "_stats"))
                        .map(_ -> category))
                .collect(Collectors.groupingBy(category -> category, Collectors.counting()));
    }

    private static Map<String, Object> emptyListsOf(StatCategory... categories) {
        Map<String, Object> stats = new HashMap<>();
        for (StatCategory category : StatCategory.values()) {
            stats.put(category.fieldName(), List.of(categories).contains(category) ? List.of() : null);
        }
        return stats;
    }

    private static Map<String, Object> statsIn(Map<String, Object> game) {
        return map(game.get("stats"));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rowsIn(Map<String, Object> game, String category) {
        return (List<Map<String, Object>>) statsIn(game).get(category);
    }

    private String playerOf(Map<String, Object> row) {
        Object id = map(row.get("user")).get("id");
        if (viewer.id().toString().equals(id)) {
            return "viewer";
        }
        return member.id().toString().equals(id) ? "member" : "someone else";
    }
}
