package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertInputRefused;
import static com.wilton.playground.integration.StatsTestClient.assertRefused;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.util.StringUtils;
import reactor.core.Disposable;

class StatsHiddenPlayersIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VIEWER_SUB = "shp-viewer";
    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;
    private static final String FIVE_ON_FIVE = "format: FIVE_ON_FIVE";
    private static final String GAME_USER = "user { __typename ... on User { id } ... on HiddenUser { id } }";

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Account owner;
    private Account viewer;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("shp-owner");
        viewer = account(VIEWER_SUB);
        member = account("shp-member");
    }

    static Stream<Arguments> everyStatistic() {
        return Stream.of(
                arguments(StatsMutation.BASKETBALL, "basketball", FIVE_ON_FIVE, "assists: 2"),
                arguments(StatsMutation.PICKLEBALL, "pickleball", "format: SINGLES", "aces: 2"),
                arguments(StatsMutation.TENNIS, "tennis", "format: SINGLES", "aces: 2"),
                arguments(StatsMutation.VOLLEYBALL, "volleyball", "format: INDOOR", "kills: 2"),
                arguments(StatsMutation.BASEBALL_BATTING, "baseball", "innings: 9", "hits: 2"),
                arguments(StatsMutation.BASEBALL_PITCHING, "baseball", "innings: 9", "strikeouts: 2"),
                arguments(StatsMutation.BASEBALL_FIELDING, "baseball", "innings: 9", "putouts: 2"),
                arguments(StatsMutation.FOOTBALL_OFFENSIVE, "football", "format: FLAG_FOOTBALL", "completions: 2"),
                arguments(StatsMutation.FOOTBALL_DEFENSIVE, "football", "format: FLAG_FOOTBALL", "soloTackles: 2"),
                arguments(StatsMutation.FOOTBALL_SPECIAL_TEAMS, "football", "format: FLAG_FOOTBALL", "punts: 2"));
    }

    @Test
    void everyStatistic_coversEveryStatisticEntity() {
        List<String> entities = entityManagerFactory.getMetamodel().getEntities().stream()
                .map(EntityType::getJavaType)
                .filter(AbstractStatistic.class::isAssignableFrom)
                .map(type -> StringUtils.uncapitalize(type.getSimpleName()))
                .toList();

        assertThat(everyStatistic().map(statistic -> ((StatsMutation) statistic.get()[0]).queryField()))
                .containsExactlyInAnyOrderElementsOf(entities);
    }

    @ParameterizedTest
    @MethodSource("everyStatistic")
    void gameQuery_leavesOutTheOtherPersonOfABlock_forBothOfThem(
            StatsMutation statistic, String sport, String metadata, String values) {
        String gameId = startedGame(sport, metadata, viewer, member);
        saveRows(statistic, gameId, values, viewer, member);
        block(viewer, member);

        assertThat(playersOf(viewer.tester(), statistic, ofGame(gameId))).containsExactly("viewer");
        assertThat(playersOf(member.tester(), statistic, ofGame(gameId))).containsExactly("member");
        assertThat(playersOf(owner.tester(), statistic, ofGame(gameId))).containsExactlyInAnyOrder("viewer", "member");
    }

    @ParameterizedTest
    @MethodSource("everyStatistic")
    void playerQuery_leavesOutTheOtherPersonOfABlock(
            StatsMutation statistic, String sport, String metadata, String values) {
        String gameId = startedGame(sport, metadata, viewer, member);
        saveRows(statistic, gameId, values, viewer, member);
        block(member, viewer);

        String ofBoth = "userIds: [%s, %s]".formatted(viewer.id(), member.id());
        assertThat(playersOf(viewer.tester(), statistic, ofBoth)).containsExactly("viewer");
        assertThat(playersOf(viewer.tester(), statistic, ofGame(gameId) + ", " + ofBoth))
                .containsExactly("viewer");
        assertThat(playersOf(owner.tester(), statistic, ofBoth)).containsExactlyInAnyOrder("viewer", "member");
    }

    @Test
    void signedOutViewer_seesEveryRow() {
        String gameId = basketballGameWithBothRows();
        block(viewer, member);

        assertThat(playersOf(graphQlTester, StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactlyInAnyOrder("viewer", "member");
    }

    @Test
    void unblock_bringsTheRowBack() {
        String gameId = basketballGameWithBothRows();
        block(viewer, member);
        assertThat(playersOf(viewer.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactly("viewer");

        unblock(viewer, member);

        assertThat(playersOf(viewer.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactlyInAnyOrder("viewer", "member");
        assertThat(playersOf(member.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactlyInAnyOrder("viewer", "member");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    1 | []                                    | 1 4 6 | 0 2 3 5
                    2 | []                                    | 1 4 6 | 0 2 3 5
                    3 | []                                    | 1 4 6 | 0 2 3 5
                    4 | []                                    | 1 4 6 | 0 2 3 5
                    2 | []                                    | 0 3   | 1 2 4 5 6
                    1 | [{ field: ASSISTS, direction: DESC }] | 1 4 6 | 3 5 0 2
                    2 | [{ field: ASSISTS, direction: DESC }] | 1 4 6 | 3 5 0 2
                    2 | [{ field: ASSISTS, direction: DESC }] | 0 3   | 5 1 4 2 6
                    """)
    void hiddenRowsAnywhere_everyVisibleRowOnce_onFullPages_forwardAndBackward(
            int pageSize, String sort, String hidden, String visible) {
        List<Account> players = IntStream.rangeClosed(1, 7)
                .mapToObj(number -> account("shp-player-" + number))
                .sorted(Comparator.comparing(Account::id))
                .toList();
        String gameId = startedGame("basketball", FIVE_ON_FIVE, players.toArray(Account[]::new));
        List<Integer> assists = List.of(4, 7, 2, 9, 5, 8, 1);
        String[] rows = IntStream.range(0, players.size())
                .mapToObj(index -> row(players.get(index).id(), "assists: " + assists.get(index)))
                .toArray(String[]::new);
        assertSaved(save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows), StatsMutation.BASKETBALL);
        indexes(hidden).forEach(index -> block(owner, players.get(index)));
        List<Integer> expected = indexes(visible);

        List<Integer> forward = new ArrayList<>();
        String cursor = null;
        boolean anotherPage = true;
        while (anotherPage) {
            Map<String, Object> page = page(gameId, sort, "first: %d, after: $cursor".formatted(pageSize), cursor);
            List<Integer> onPage = playersOn(page, players);
            assertThat(onPage).hasSize(Math.min(pageSize, expected.size() - forward.size()));
            forward.addAll(onPage);
            cursor = endCursor(page);
            anotherPage = (boolean) map(page.get("pageInfo")).get("hasNextPage");
            assertThat(anotherPage).as("another page").isEqualTo(forward.size() < expected.size());
        }
        assertThat(forward).containsExactlyElementsOf(expected);

        List<Integer> beforeTheLast = expected.subList(0, expected.size() - 1);
        List<Integer> backward = new ArrayList<>();
        anotherPage = true;
        while (anotherPage) {
            Map<String, Object> page = page(gameId, sort, "last: %d, before: $cursor".formatted(pageSize), cursor);
            List<Integer> onPage = playersOn(page, players);
            assertThat(onPage).hasSize(Math.min(pageSize, beforeTheLast.size() - backward.size()));
            backward.addAll(0, onPage);
            cursor = startCursor(page);
            anotherPage = (boolean) map(page.get("pageInfo")).get("hasPreviousPage");
            assertThat(anotherPage).as("another page").isEqualTo(backward.size() < beforeTheLast.size());
        }
        assertThat(backward).containsExactlyElementsOf(beforeTheLast);
    }

    @Test
    void lastWithoutBefore_chosenSort_startsAtItsEnd_andWalksBackToItsStart() {
        String sort = "[{ field: ASSISTS, direction: DESC }]";
        List<Account> players = List.of(owner, viewer, member);
        String gameId = startedGame("basketball", FIVE_ON_FIVE, owner, viewer, member);
        assertSaved(
                save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        row(owner.id(), "assists: 4"),
                        row(viewer.id(), "assists: 9"),
                        row(member.id(), "assists: 2")),
                StatsMutation.BASKETBALL);

        Map<String, Object> end = page(gameId, sort, "last: 2, before: $cursor", null);
        assertThat(playersOn(end, players)).containsExactly(0, 2);
        assertThat(map(end.get("pageInfo"))).containsEntry("hasPreviousPage", true);
        assertThat(map(end.get("pageInfo"))).containsEntry("hasNextPage", false);

        Map<String, Object> start = page(gameId, sort, "last: 2, before: $cursor", startCursor(end));
        assertThat(playersOn(start, players)).containsExactly(1);
        assertThat(map(start.get("pageInfo"))).containsEntry("hasPreviousPage", false);
    }

    @Test
    void lastWithoutBefore_noRows_isAnEmptyPage() {
        String gameId = startedGame("basketball", FIVE_ON_FIVE, viewer);

        Map<String, Object> page = page(gameId, "[]", "last: 2, before: $cursor", null);

        assertThat((List<?>) page.get("edges")).isEmpty();
        assertThat(map(page.get("pageInfo")))
                .containsEntry("hasPreviousPage", false)
                .containsEntry("hasNextPage", false)
                .containsEntry("startCursor", null)
                .containsEntry("endCursor", null);
    }

    @ParameterizedTest
    @MethodSource("everyStatistic")
    void saveForTheOtherPersonOfABlock_isAnsweredAsForSomeoneNotInTheGame_untilTheUnblock(
            StatsMutation statistic, String sport, String metadata, String values) {
        Account stranger = account("shp-stranger");
        String gameId = startedGame(sport, metadata, viewer, member);

        block(owner, member);
        assertSavesRefused(owner, statistic, gameId, values, member, stranger);
        unblock(owner, member);

        block(member, owner);
        assertSavesRefused(owner, statistic, gameId, values, member, stranger);
        unblock(member, owner);

        assertThat(singleSave(owner, statistic, gameId, member, values).get("__typename"))
                .isEqualTo(statistic.responseType().replace("Bulk", ""));
        saveRows(statistic, gameId, values, viewer, member);
        assertThat(playersOf(owner.tester(), statistic, ofGame(gameId))).containsExactlyInAnyOrder("viewer", "member");
    }

    @Test
    void saverWithoutEntryRights_getsTheSameAnswerForABlockedPlayerAsForSomeoneNotInTheGame() {
        Account outsider = account("shp-outsider");
        Account stranger = account("shp-stranger");
        Account blockedStranger = account("shp-blocked-stranger");
        String gameId = startedGame("basketball", FIVE_ON_FIVE, viewer, member);
        block(outsider, member);
        block(outsider, blockedStranger);

        assertSavesRefused(outsider, StatsMutation.BASKETBALL, gameId, "assists: 2", member, stranger);
        assertSavesRefused(outsider, StatsMutation.BASKETBALL, gameId, "assists: 2", blockedStranger, stranger);
        assertRefused(save(outsider.tester(), StatsMutation.BASKETBALL, gameId, "id", row(viewer.id(), "assists: 2")));
    }

    @Test
    void refusedSave_keepsTheRowSavedBeforeTheBlock() {
        String gameId = basketballGameWithBothRows();
        block(member, owner);

        assertThat(singleSave(owner, StatsMutation.BASKETBALL, gameId, member, "assists: 9"))
                .containsEntry("code", "PLAYER_NOT_IN_GAME");
        assertInputRefused(
                save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        row(viewer.id(), "assists: 9"),
                        row(member.id(), "assists: 9")),
                StatsMutation.BASKETBALL,
                "PLAYER_NOT_IN_GAME",
                "stats[1].userId");

        graphQlTester
                .document(
                        "query { basketballStats(input: { gameIds: [%s] }, first: 10) { edges { node { assists } } } }"
                                .formatted(gameId))
                .execute()
                .path("basketballStats.edges[*].node.assists")
                .entityList(Integer.class)
                .containsExactly(2, 2);
    }

    @Test
    void bulkSave_namesTheFirstRefusedRow_whicheverTheReason() {
        Account stranger = account("shp-stranger");
        String gameId = startedGame("basketball", FIVE_ON_FIVE, viewer, member);
        block(owner, member);
        String fine = row(viewer.id(), "assists: 2");
        String blocked = row(member.id(), "assists: 2");
        String absent = row(stranger.id(), "assists: 2");

        for (List<String> rows : List.of(List.of(fine, blocked, absent), List.of(fine, absent, blocked))) {
            assertInputRefused(
                    save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows.toArray(String[]::new)),
                    StatsMutation.BASKETBALL,
                    "PLAYER_NOT_IN_GAME",
                    "stats[1].userId");
        }
    }

    @Test
    void savedEvent_leavesOutTheRowOfTheOtherPersonOfABlock() throws InterruptedException {
        String gameId = startedGame("basketball", FIVE_ON_FIVE, viewer, member);
        block(member, viewer);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester(VIEWER_SUB)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) {
                            ... on BasketballStatsSavedEvent { basketballStats { %s } }
                          }
                        }
                        """.formatted(gameId, GAME_USER))
                .executeSubscription()
                .toFlux()
                .skip(1)
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            saveRows(StatsMutation.BASKETBALL, gameId, "assists: 2", viewer, member);

            GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(push != null).as("subscription push").isTrue();
            assertThat(labels(push.path("gameEvents.basketballStats[*].user")
                            .entityList(MAP)
                            .get()))
                    .containsExactly("viewer");
        } finally {
            subscription.dispose();
        }
    }

    private String basketballGameWithBothRows() {
        String gameId = startedGame("basketball", FIVE_ON_FIVE, viewer, member);
        saveRows(StatsMutation.BASKETBALL, gameId, "assists: 2", viewer, member);
        return gameId;
    }

    private String startedGame(String sport, String metadata, Account... players) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { startDate: \"2026-04-01T18:00:00Z\", metadata: { %s }, visibility: PUBLIC } })"
                        .formatted(sport, metadata),
                "... on CreateGameResponse { game { id } }");
        String gameId = (String) map(created.get("game")).get("id");
        String userIds = Arrays.stream(players)
                .map(player -> player.id().toString())
                .collect(Collectors.joining(", ", "userIds: [", "]"));
        if (metadata.contains("SINGLES")) {
            assertThat(mutationTypename(
                            owner,
                            "addGameParticipants(input: { individuals: { gameId: %s, %s } })"
                                    .formatted(gameId, userIds)))
                    .isEqualTo("AddGameParticipantsResponse");
        } else {
            assertThat(mutationTypename(
                            owner,
                            "addGameParticipant(input: { teamInstance: { gameId: %s, name: \"Home\", %s } })"
                                    .formatted(gameId, userIds)))
                    .isEqualTo("AddGameParticipantResponse");
        }
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
        return gameId;
    }

    private void saveRows(StatsMutation statistic, String gameId, String values, Account... players) {
        String[] rows =
                Arrays.stream(players).map(player -> row(player.id(), values)).toArray(String[]::new);
        assertSaved(save(owner.tester(), statistic, gameId, "id", rows), statistic);
    }

    private void assertSavesRefused(
            Account saver, StatsMutation statistic, String gameId, String values, Account blocked, Account stranger) {
        assertThat(singleSave(saver, statistic, gameId, blocked, values))
                .isEqualTo(singleSave(saver, statistic, gameId, stranger, values))
                .isEqualTo(notInGame("userId"));
        assertThat(bulkSaveWithTheViewer(saver, statistic, gameId, blocked, values))
                .isEqualTo(bulkSaveWithTheViewer(saver, statistic, gameId, stranger, values))
                .isEqualTo(notInGame(statistic.rows() + "[1].userId"));
        assertThat(playersOf(viewer.tester(), statistic, ofGame(gameId))).isEmpty();
    }

    private static Map<String, Object> notInGame(String field) {
        return Map.of(
                "__typename",
                "InvalidInputError",
                "code",
                "PLAYER_NOT_IN_GAME",
                "field",
                field,
                "message",
                "This person isn't in this game.");
    }

    private static String ofGame(String gameId) {
        return "gameIds: [%s]".formatted(gameId);
    }

    private static Map<String, Object> singleSave(
            Account saver, StatsMutation statistic, String gameId, Account player, String values) {
        return mutation(
                saver,
                "%s(input: { gameId: %s, userId: %s, %s })"
                        .formatted(statistic.singlePlayerField(), gameId, player.id(), values),
                "... on InvalidInputError { code field message }");
    }

    private Map<String, Object> bulkSaveWithTheViewer(
            Account saver, StatsMutation statistic, String gameId, Account player, String values) {
        return save(saver.tester(), statistic, gameId, "id", row(viewer.id(), values), row(player.id(), values))
                .path(statistic.field())
                .entity(MAP)
                .get();
    }

    private static void unblock(Account blocker, Account blocked) {
        assertThat(mutationTypename(blocker, "unblockUser(input: { userId: %s })".formatted(blocked.id())))
                .isEqualTo("UnblockUserResponse");
    }

    private static void assertSaved(GraphQlTester.Response response, StatsMutation statistic) {
        response.path(statistic.field() + ".__typename").entity(String.class).isEqualTo(statistic.responseType());
    }

    private List<String> playersOf(HttpGraphQlTester reader, StatsMutation statistic, String filter) {
        List<Map<String, Object>> users = reader.document("""
                        query {
                          %s(input: { %s }, first: 10) {
                            edges { node { user { __typename ... on User { id } } } }
                          }
                        }
                        """.formatted(statistic.queryField(), filter))
                .execute()
                .path(statistic.queryField() + ".edges[*].node.user")
                .entityList(MAP)
                .get();
        return labels(users);
    }

    private Map<String, Object> page(String gameId, String sort, String range, String cursor) {
        return owner.tester()
                .document("""
                        query($cursor: String) {
                          basketballStats(input: { gameIds: [%s] }, sort: %s, %s) {
                            edges { cursor node { user { ... on User { id } } } }
                            pageInfo { hasNextPage hasPreviousPage startCursor endCursor }
                          }
                        }
                        """.formatted(gameId, sort, range))
                .variable("cursor", cursor)
                .execute()
                .path("basketballStats")
                .entity(MAP)
                .get();
    }

    private static List<Integer> playersOn(Map<String, Object> page, List<Account> players) {
        List<String> ids =
                players.stream().map(player -> player.id().toString()).toList();
        return ((List<?>) page.get("edges"))
                .stream()
                        .map(edge -> map(map(map(edge).get("node")).get("user")).get("id"))
                        .map(ids::indexOf)
                        .toList();
    }

    private static String startCursor(Map<String, Object> page) {
        return cursorOf(((List<?>) page.get("edges")).getFirst(), page, "startCursor");
    }

    private static String endCursor(Map<String, Object> page) {
        return cursorOf(((List<?>) page.get("edges")).getLast(), page, "endCursor");
    }

    private static String cursorOf(Object edge, Map<String, Object> page, String pageInfoField) {
        String cursor = (String) map(edge).get("cursor");
        assertThat(cursor.equals(map(page.get("pageInfo")).get(pageInfoField)))
                .as("%s is the cursor of a visible row", pageInfoField)
                .isTrue();
        return cursor;
    }

    private static List<Integer> indexes(String text) {
        return Arrays.stream(text.split(" ")).map(Integer::valueOf).toList();
    }

    private List<String> labels(List<Map<String, Object>> players) {
        return players.stream().map(this::label).toList();
    }

    private String label(Map<String, Object> player) {
        if ("HiddenUser".equals(player.get("__typename"))) {
            return "hidden";
        }
        Object id = player.get("id");
        if (viewer.id().toString().equals(id)) {
            return "viewer";
        }
        return member.id().toString().equals(id) ? "member" : "someone else";
    }
}
