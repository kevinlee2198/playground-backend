package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.REFUSAL;
import static com.wilton.playground.integration.StatsTestClient.answer;
import static com.wilton.playground.integration.StatsTestClient.row;
import static com.wilton.playground.integration.StatsTestClient.save;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import com.wilton.playground.statistic.domain.AbstractStatistic;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.util.StringUtils;

class StatsOfNamelessAthletesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String FIVE_ON_FIVE = "format: FIVE_ON_FIVE";
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Account owner;
    private Account viewer;
    private Account member;

    @BeforeEach
    void provisionAccounts() {
        owner = account("shp-owner");
        viewer = account("shp-viewer");
        member = account("shp-member");
    }

    static Stream<Arguments> everyStatistic() {
        return Stream.of(
                arguments(StatsMutation.BASKETBALL, "basketball", FIVE_ON_FIVE, "assists: 2"),
                arguments(StatsMutation.PICKLEBALL, "pickleball", "format: SINGLES", "aces: 2"),
                arguments(StatsMutation.TENNIS, "tennis", "format: SINGLES", "aces: 2"),
                arguments(StatsMutation.VOLLEYBALL, "volleyball", "format: INDOOR", "kills: 2"),
                arguments(StatsMutation.SOCCER, "soccer", "format: FIVE_ON_FIVE", "goals: 2"),
                arguments(StatsMutation.BASEBALL_BATTING, "baseball", "innings: 9", "hits: 2"),
                arguments(StatsMutation.BASEBALL_PITCHING, "baseball", "innings: 9", "strikeouts: 2"),
                arguments(StatsMutation.BASEBALL_FIELDING, "baseball", "innings: 9", "putouts: 2"),
                arguments(StatsMutation.FOOTBALL_OFFENSIVE, "football", "format: FLAG_FOOTBALL", "completions: 2"),
                arguments(StatsMutation.FOOTBALL_DEFENSIVE, "football", "format: FLAG_FOOTBALL", "soloTackles: 2"),
                arguments(StatsMutation.FOOTBALL_SPECIAL_TEAMS, "football", "format: FLAG_FOOTBALL", "punts: 2"));
    }

    @Test
    @Tag("conventions")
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
    void fiveViewers_getTheSameRowsInTheSameOrder_andOnlyThePersonDiffers(
            StatsMutation statistic, String sport, String metadata, String values) {
        Account inABlock = account("shp-in-a-block");
        String gameId = startedGame(owner, sport, metadata, viewer, member);
        saveRows(statistic, gameId, values, viewer, member);
        block(inABlock, member);
        String filter = ofGame(gameId);

        List<Object> rows = rowsWithoutPersons(owner.tester(), statistic, filter);
        assertThat(rows).hasSize(2);
        for (HttpGraphQlTester reader : List.of(
                viewer.tester(), inABlock.tester(), account("shp-stranger").tester(), graphQlTester)) {
            assertThat(rowsWithoutPersons(reader, statistic, filter)).isEqualTo(rows);
        }

        assertThat(playersOf(inABlock.tester(), statistic, filter)).containsExactly("viewer", "nobody");
        assertThat(playersOf(member.tester(), statistic, filter)).containsExactly("viewer", "member");
        assertThat(playersOf(graphQlTester, statistic, filter)).containsExactly("viewer", "member");
    }

    @ParameterizedTest
    @MethodSource("everyStatistic")
    void askingForAnAccountInABlock_isAnsweredAsForSomebodyWithoutRows(
            StatsMutation statistic, String sport, String metadata, String values) {
        Account withoutRows = account("shp-without-rows");
        String gameId = startedGame(owner, sport, metadata, viewer, member);
        saveRows(statistic, gameId, values, viewer, member);
        block(member, viewer);

        for (String games : List.of("", ofGame(gameId) + ", ")) {
            assertThat(answerTo(viewer, statistic, games + ofUsers(member)))
                    .isEqualTo(answerTo(viewer, statistic, games + ofUsers(withoutRows)))
                    .containsEntry("edges", List.of());
            assertThat(playersOf(viewer.tester(), statistic, games + ofUsers(viewer, member)))
                    .containsExactly("viewer");
            assertThat(playersOf(owner.tester(), statistic, games + ofUsers(viewer, member)))
                    .containsExactly("viewer", "member");
        }
    }

    @Test
    void unblock_bringsThePersonBack() {
        String gameId = basketballGameWithBothRows();
        block(viewer, member);
        assertThat(playersOf(viewer.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactly("viewer", "nobody");
        assertThat(playersOf(member.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactly("nobody", "member");

        unblock(viewer, member);

        assertThat(playersOf(viewer.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactly("viewer", "member");
        assertThat(playersOf(member.tester(), StatsMutation.BASKETBALL, ofGame(gameId)))
                .containsExactly("viewer", "member");
    }

    @Test
    void aCursor_holdsOnlyTheRow_itsPlaceAndTheValueSortedBy() {
        String gameId = basketballGameWithBothRows();
        block(viewer, member);
        Long place = rosters.placeOf(gameId, member.id());

        Map<String, Object> byPlace = page(viewer, gameId, "[]", "first: 5, after: $cursor", null);
        Map<String, Object> byAssists =
                page(viewer, gameId, "[{ field: ASSISTS, direction: DESC }]", "first: 5, after: $cursor", null);

        Long row = Long.valueOf(
                (String) map(listOf(byPlace.get("edges")).getLast().get("node")).get("id"));
        assertThat(numbersIn(endCursor(byPlace))).containsExactlyInAnyOrder(row, place);
        assertThat(numbersIn(endCursor(byAssists))).containsExactlyInAnyOrder(row, place, 2L);
    }

    @Test
    void aCursorOfAnotherOrder_isRefused() {
        String gameId = basketballGameWithBothRows();
        String cursor = endCursor(page(viewer, gameId, "[]", "first: 1, after: $cursor", null));

        assertThat(errorClassifications(viewer, """
                        query {
                          basketballStats(input: { gameIds: [%s] }, sort: [{ field: ASSISTS, direction: DESC }], first: 1, after: "%s") {
                            edges { node { id } }
                          }
                        }
                        """.formatted(gameId, cursor))).containsExactly("BAD_REQUEST");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                    1 | []                                    | 0 1 2 3 4 5 6
                    3 | []                                    | 0 1 2 3 4 5 6
                    2 | [{ field: ASSISTS, direction: DESC }] | 3 5 1 4 0 2 6
                    3 | [{ field: ASSISTS, direction: DESC }] | 3 5 1 4 0 2 6
                    """)
    void athletesWithoutAName_keepTheirRowOnThePage_forwardAndBackward(int pageSize, String sort, String order) {
        List<Account> players = IntStream.rangeClosed(1, 7)
                .mapToObj(number -> account("shp-player-" + number))
                .toList();
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, players.toArray(Account[]::new));
        List<Long> places = players.stream()
                .map(player -> rosters.placeOf(gameId, player.id()))
                .sorted()
                .toList();
        List<Integer> assists = List.of(4, 7, 2, 9, 5, 8, 1);
        String[] rows = IntStream.range(0, places.size())
                .mapToObj(index -> row(places.get(index), "assists: " + assists.get(index)))
                .toArray(String[]::new);
        assertSaved(save(owner.tester(), StatsMutation.BASKETBALL, gameId, "id", rows), StatsMutation.BASKETBALL);
        List.of(0, 3).forEach(index -> block(owner, players.get(index)));
        List<Integer> expected =
                Arrays.stream(order.split(" ")).map(Integer::valueOf).toList();

        List<Integer> forward = new ArrayList<>();
        String cursor = null;
        boolean anotherPage = true;
        while (anotherPage) {
            Map<String, Object> page =
                    page(owner, gameId, sort, "first: %d, after: $cursor".formatted(pageSize), cursor);
            List<Integer> onPage = indexesOn(page, places);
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
            Map<String, Object> page =
                    page(owner, gameId, sort, "last: %d, before: $cursor".formatted(pageSize), cursor);
            List<Integer> onPage = indexesOn(page, places);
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
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, owner, viewer, member);
        List<Long> places = Stream.of(owner, viewer, member)
                .map(player -> rosters.placeOf(gameId, player.id()))
                .toList();
        assertSaved(
                save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        row(places.get(0), "assists: 4"),
                        row(places.get(1), "assists: 9"),
                        row(places.get(2), "assists: 2")),
                StatsMutation.BASKETBALL);

        Map<String, Object> end = page(owner, gameId, sort, "last: 2, before: $cursor", null);
        assertThat(indexesOn(end, places)).containsExactly(0, 2);
        assertThat(map(end.get("pageInfo"))).containsEntry("hasPreviousPage", true);
        assertThat(map(end.get("pageInfo"))).containsEntry("hasNextPage", false);

        Map<String, Object> start = page(owner, gameId, sort, "last: 2, before: $cursor", startCursor(end));
        assertThat(indexesOn(start, places)).containsExactly(1);
        assertThat(map(start.get("pageInfo"))).containsEntry("hasPreviousPage", false);
    }

    @Test
    void lastWithoutBefore_noRows_isAnEmptyPage() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer);

        Map<String, Object> page = page(owner, gameId, "[]", "last: 2, before: $cursor", null);

        assertThat((List<?>) page.get("edges")).isEmpty();
        assertThat(map(page.get("pageInfo")))
                .containsEntry("hasPreviousPage", false)
                .containsEntry("hasNextPage", false)
                .containsEntry("startCursor", null)
                .containsEntry("endCursor", null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aSaveForAnAthleteWithoutAName_worksLikeAnyOther(boolean blockedByTheSaver) {
        String gameId = basketballGameWithBothRows();
        block(blockedByTheSaver ? owner : member, blockedByTheSaver ? member : owner);

        Map<String, Object> saved = answer(
                save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "assists " + ATHLETE,
                        row(rosters.placeOf(gameId, viewer.id()), "assists: 8"),
                        row(rosters.placeOf(gameId, member.id()), "assists: 9")),
                StatsMutation.BASKETBALL);

        assertThat(listOf(saved.get("stats")))
                .extracting(stats -> stats.get("assists"))
                .containsExactly(8, 9);
        assertThat(listOf(saved.get("stats"))).extracting(this::playerOf).containsExactly("viewer", "nobody");
    }

    @Test
    void saverWithoutEntryRights_isRefused_whoeverTheAthleteIs() {
        Account outsider = account("shp-outsider");
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        String otherGame = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer);
        block(outsider, member);

        for (Long athleteId : List.of(
                rosters.placeOf(gameId, viewer.id()),
                rosters.placeOf(gameId, member.id()),
                rosters.placeOf(otherGame, viewer.id()),
                RosterTestFixtures.NO_PLACE)) {
            assertThat(answer(
                            save(
                                    outsider.tester(),
                                    StatsMutation.BASKETBALL,
                                    gameId,
                                    "id",
                                    row(athleteId, "steals: 1")),
                            StatsMutation.BASKETBALL))
                    .isEqualTo(REFUSAL);
        }
    }

    private String basketballGameWithBothRows() {
        String gameId = startedGame(owner, "basketball", FIVE_ON_FIVE, viewer, member);
        saveRows(StatsMutation.BASKETBALL, gameId, "assists: 2", viewer, member);
        return gameId;
    }

    private void saveRows(StatsMutation statistic, String gameId, String values, Account... players) {
        String[] rows = Arrays.stream(players)
                .map(player -> row(rosters.placeOf(gameId, player.id()), values))
                .toArray(String[]::new);
        assertSaved(save(owner.tester(), statistic, gameId, "id", rows), statistic);
    }

    private static String ofGame(String gameId) {
        return "gameIds: [%s]".formatted(gameId);
    }

    private static String ofUsers(Account... accounts) {
        return "userIds: %s".formatted(Arrays.stream(accounts).map(Account::id).toList());
    }

    private static void unblock(Account blocker, Account blocked) {
        assertThat(mutationTypename(blocker, "unblockUser(input: { userId: %s })".formatted(blocked.id())))
                .isEqualTo("UnblockUserResponse");
    }

    private static void assertSaved(GraphQlTester.Response response, StatsMutation statistic) {
        response.path(statistic.field() + ".__typename").entity(String.class).isEqualTo(statistic.responseType());
    }

    private static Map<String, Object> answerTo(Account reader, StatsMutation statistic, String filter) {
        return answerTo(reader.tester(), statistic, filter);
    }

    private static Map<String, Object> answerTo(HttpGraphQlTester reader, StatsMutation statistic, String filter) {
        return reader.document("""
                        query {
                          %s(input: { %s }, first: 10) {
                            edges { cursor node { id version game { id } %s } }
                            pageInfo { hasNextPage hasPreviousPage startCursor endCursor }
                          }
                        }
                        """.formatted(statistic.queryField(), filter, ATHLETE))
                .execute()
                .path(statistic.queryField())
                .entity(MAP)
                .get();
    }

    private static List<Object> rowsWithoutPersons(HttpGraphQlTester reader, StatsMutation statistic, String filter) {
        List<Object> rows = new ArrayList<>();
        for (Map<String, Object> edge :
                listOf(answerTo(reader, statistic, filter).get("edges"))) {
            Map<String, Object> row = map(edge.get("node"));
            rows.add(List.of(
                    edge.get("cursor"),
                    row.get("id"),
                    row.get("version"),
                    row.get("game"),
                    map(row.get("athlete")).get("id")));
        }
        return rows;
    }

    private List<String> playersOf(HttpGraphQlTester reader, StatsMutation statistic, String filter) {
        return listOf(answerTo(reader, statistic, filter).get("edges")).stream()
                .map(edge -> playerOf(map(edge.get("node"))))
                .toList();
    }

    private static Map<String, Object> page(Account reader, String gameId, String sort, String range, String cursor) {
        return reader.tester()
                .document("""
                        query($cursor: String) {
                          basketballStats(input: { gameIds: [%s] }, sort: %s, %s) {
                            edges { cursor node { id athlete { id } } }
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

    private static List<Integer> indexesOn(Map<String, Object> page, List<Long> places) {
        return listOf(page.get("edges")).stream()
                .map(edge -> map(map(edge.get("node")).get("athlete")).get("id"))
                .map(id -> places.indexOf(Long.valueOf((String) id)))
                .toList();
    }

    private static String startCursor(Map<String, Object> page) {
        return cursorOf(listOf(page.get("edges")).getFirst(), page, "startCursor");
    }

    private static String endCursor(Map<String, Object> page) {
        return cursorOf(listOf(page.get("edges")).getLast(), page, "endCursor");
    }

    private static String cursorOf(Map<String, Object> edge, Map<String, Object> page, String pageInfoField) {
        String cursor = (String) edge.get("cursor");
        assertThat(cursor.equals(map(page.get("pageInfo")).get(pageInfoField)))
                .as("%s is the cursor of a row on the page", pageInfoField)
                .isTrue();
        return cursor;
    }

    private static List<Long> numbersIn(String cursor) {
        String decoded = new String(Base64.getDecoder().decode(cursor), StandardCharsets.UTF_8);
        return NUMBER.matcher(decoded)
                .results()
                .map(MatchResult::group)
                .map(Long::valueOf)
                .toList();
    }

    private String playerOf(Map<String, Object> row) {
        return playerOf(row, viewer, member);
    }
}
