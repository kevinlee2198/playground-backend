package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
import static com.wilton.playground.integration.StatsTestClient.expecting;
import static com.wilton.playground.integration.StatsTestClient.incremented;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.saveAgain;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.shared.StatCategory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class GameStatsChangedEventIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VIEWER_SUB = "gsce-viewer";
    private static final String MEMBER_SUB = "gsce-member";
    private static final String OUTSIDER_SUB = "gsce-outsider";
    private static final String FIVE_ON_FIVE = "format: FIVE_ON_FIVE";
    private static final String ROW = "id version user { __typename ... on User { id } }";
    private static final String BASKETBALL_ROWS =
            "... on GameStatsChangedEvent { stats { basketball { assists %s } } }".formatted(ROW);
    private static final int ROUNDS = 20;

    private Account owner;
    private Account viewer;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("gsce-owner");
        viewer = account(VIEWER_SUB);
        member = account(MEMBER_SUB);
        account(OUTSIDER_SUB);
    }

    @ParameterizedTest
    @MethodSource("com.wilton.playground.integration.StatsHiddenPlayersIntegrationTest#everyStatistic")
    void everyCategory_sendsAllItsRows(StatsMutation statistic, String sport, String metadata, String values) {
        String gameId = startedGame(owner, sport, metadata, viewer, member);
        String field = values.substring(0, values.indexOf(':'));
        String category = StatCategory.valueOf(statistic.name()).fieldName();
        String everyCategory = Arrays.stream(StatCategory.values())
                .map(StatCategory::fieldName)
                .map(name -> "%s { %s %s }".formatted(name, ROW, name.equals(category) ? field : ""))
                .collect(Collectors.joining(" "));
        saveRows(statistic, gameId, row(viewer.id(), values), row(member.id(), values));

        try (GameEventFeed feed = listen(
                OUTSIDER_SUB, gameId, "... on GameStatsChangedEvent { stats { %s } }".formatted(everyCategory))) {
            saveRows(statistic, gameId, row(viewer.id(), field + ": 3"));

            Map<String, Object> stats = map(statsIn(feed.next()));

            assertThat(stats).hasSize(StatCategory.values().length);
            assertThat(stats.entrySet())
                    .filteredOn(entry -> entry.getValue() != null)
                    .extracting(Map.Entry::getKey)
                    .containsExactly(category);
            assertThat(rowsIn(stats, category))
                    .isEqualTo(owner.tester()
                            .document("query { %s(input: { gameIds: [%s] }, first: 10) { edges { node { %s %s } } } }"
                                    .formatted(statistic.queryField(), gameId, ROW, field))
                            .execute()
                            .path(statistic.queryField() + ".edges[*].node")
                            .entityList(MAP)
                            .get())
                    .extracting(row -> playerOf(row), row -> row.get(field), row -> row.get("version"))
                    .containsExactlyInAnyOrder(tuple(viewer.id(), 3, 1), tuple(member.id(), 2, 0));
        }
    }

    @Test
    void twoSavesAtOnce_ofDifferentPlayers_theLastEventHasBoth() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            for (int round = 1; round <= ROUNDS; round++) {
                int assists = round;
                CompletableFuture.allOf(
                                CompletableFuture.runAsync(() -> saveAssists(gameId, assists, viewer)),
                                CompletableFuture.runAsync(() -> saveAssists(gameId, assists, member)))
                        .join();

                feed.next();
                assertThat(basketballIn(feed.next()))
                        .as("round %d", round)
                        .extracting(row -> row.get("assists"))
                        .containsExactly(assists, assists);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rowOfTheOtherPersonOfABlock_isLeftOut_forBothOfThem_andForNobodyElse(boolean blockedByTheViewer) {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        block(blockedByTheViewer ? viewer : member, blockedByTheViewer ? member : viewer);

        try (GameEventFeed ofTheViewer = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofTheMember = listen(MEMBER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS);
                GameEventFeed ofAnyone = GameEventFeed.listening(unauthenticatedWsTester(), gameId, BASKETBALL_ROWS)) {
            saveAssists(gameId, 2, viewer, member);

            assertThat(playersIn(ofTheViewer.next())).containsExactly(viewer.id());
            assertThat(playersIn(ofTheMember.next())).containsExactly(member.id());
            assertThat(playersIn(ofTheOutsider.next())).containsExactlyInAnyOrder(viewer.id(), member.id());
            assertThat(playersIn(ofAnyone.next())).containsExactlyInAnyOrder(viewer.id(), member.id());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void blockMadeWhileListening_countsFromTheNextEvent(boolean blockedByTheViewer) {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            saveAssists(gameId, 1, viewer, member);
            assertThat(playersIn(feed.next())).containsExactlyInAnyOrder(viewer.id(), member.id());

            block(blockedByTheViewer ? viewer : member, blockedByTheViewer ? member : viewer);
            saveAssists(gameId, 2, viewer, member);

            assertThat(playersIn(feed.next())).containsExactly(viewer.id());
        }
    }

    @Test
    void playerRemovedFromARecordedGame_sendsTheShorterList() {
        makeMutualFollows(owner.tester(), owner.id(), viewer.tester(), viewer.id());
        String gameId = logBasketball(owner, named("Home", me(), player(viewer)), named("Away", guest("Di")), true);
        saveAssists(gameId, 2, owner, viewer);

        try (GameEventFeed feed = listen(VIEWER_SUB, gameId, BASKETBALL_ROWS)) {
            removeFromHome(gameId, owner);

            assertThat(playersIn(nextStatsChanged(feed))).containsExactly(viewer.id());
        }
    }

    @Test
    void playerRemovedFromAPlannedGame_keepsRows_andSendsNoStats() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        saveAssists(gameId, 1, viewer, member);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            removeFromHome(gameId, member);
            saveAssists(gameId, 2, viewer);

            assertThat(statsChangedUntilTheGameIsUpdated(feed, gameId))
                    .singleElement()
                    .satisfies(event -> assertThat(basketballIn(event))
                            .extracting(GameStatsChangedEventIntegrationTest::playerOf, row -> row.get("assists"))
                            .containsExactlyInAnyOrder(tuple(viewer.id(), 2), tuple(member.id(), 1)));
        }
    }

    @Test
    void repeat_andSaveThatStoresNothing_sendNothing() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        UUID requestId = UUID.randomUUID();
        String change = incremented(viewer.id(), "ASSISTS", 2);

        try (GameEventFeed feed = listen(OUTSIDER_SUB, gameId, BASKETBALL_ROWS)) {
            for (int attempt = 0; attempt < 2; attempt++) {
                saveAgain(owner.tester(), StatsMutation.BASKETBALL, requestId, gameId, "assists", change)
                        .path("saveBasketballStats.stats[*].assists")
                        .entityList(Integer.class)
                        .containsExactly(2);
            }
            saveAgain(
                            owner.tester(),
                            StatsMutation.BASKETBALL,
                            UUID.randomUUID(),
                            gameId,
                            "assists",
                            expecting(member.id(), "assists: 8", "assists: 7"))
                    .path("saveBasketballStats.stats")
                    .entityList(Object.class)
                    .hasSize(0);

            assertThat(statsChangedUntilTheGameIsUpdated(feed, gameId)).hasSize(1);
        }
    }

    private GameEventFeed listen(String sub, String gameId, String selection) {
        return GameEventFeed.listening(authenticatedWsTester(sub), gameId, selection);
    }

    private static Map<String, Object> nextStatsChanged(GameEventFeed feed) {
        Map<String, Object> event = feed.next();
        while (!STATS_CHANGED.equals(event.get("__typename"))) {
            event = feed.next();
        }
        return event;
    }

    private List<Map<String, Object>> statsChangedUntilTheGameIsUpdated(GameEventFeed feed, String gameId) {
        assertThat(mutationTypename(
                        owner, "updateGame(input: { id: %s, description: \"Bring water\" })".formatted(gameId)))
                .isEqualTo("UpdateGameResponse");
        List<Map<String, Object>> statsChanged = new ArrayList<>();
        Map<String, Object> event = feed.next();
        while (!"GameUpdatedEvent".equals(event.get("__typename"))) {
            if (STATS_CHANGED.equals(event.get("__typename"))) {
                statsChanged.add(event);
            }
            event = feed.next();
        }
        return statsChanged;
    }

    private void removeFromHome(String gameId, Account player) {
        Long teamId = jdbcTemplate.queryForObject(
                "select id from team_instance where game_id = ? and name = 'Home'", Long.class, Long.valueOf(gameId));
        assertThat(mutationTypename(
                        owner,
                        "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                .formatted(teamId, player.id())))
                .isEqualTo("RemoveUserFromTeamInstanceResponse");
    }

    private void saveAssists(String gameId, int assists, Account... players) {
        saveRows(
                StatsMutation.BASKETBALL,
                gameId,
                Arrays.stream(players)
                        .map(player -> row(player.id(), "assists: " + assists))
                        .toArray(String[]::new));
    }

    private void saveRows(StatsMutation statistic, String gameId, String... rows) {
        StatsTestClient.save(owner.tester(), statistic, gameId, "id", rows)
                .path(statistic.field() + ".__typename")
                .entity(String.class)
                .isEqualTo(statistic.responseType());
    }

    private static Object statsIn(Map<String, Object> event) {
        assertThat(event).containsEntry("__typename", STATS_CHANGED);
        return event.get("stats");
    }

    private static List<Map<String, Object>> rowsIn(Map<String, Object> stats, String category) {
        return ((List<?>) stats.get(category))
                .stream().map(AbstractGameRecordingIntegrationTest::map).toList();
    }

    private static List<Map<String, Object>> basketballIn(Map<String, Object> event) {
        return rowsIn(map(statsIn(event)), "basketball");
    }

    private static List<Long> playersIn(Map<String, Object> event) {
        return basketballIn(event).stream()
                .map(GameStatsChangedEventIntegrationTest::playerOf)
                .toList();
    }

    private static Long playerOf(Map<String, Object> row) {
        return Long.valueOf((String) map(row.get("user")).get("id"));
    }
}
