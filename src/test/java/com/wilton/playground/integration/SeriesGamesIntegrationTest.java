package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.RosterMutations.ANSWERED;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.league.casual.service.SeriesGames;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class SeriesGamesIntegrationTest extends AbstractGameRecordingIntegrationTest {

    @Autowired
    private SeriesGames seriesGames;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account admin;
    private GroupTestFixtures groups;
    private String groupId;
    private LocalDate tomorrow;

    @BeforeEach
    void setUpGroup() {
        admin = account("series-games-admin");
        groups = new GroupTestFixtures(admin.tester());
        groupId = groups.createGroup("Weekly Singles");
        tomorrow = LocalDate.now(ZoneId.of("America/New_York")).plusDays(1);
    }

    @Test
    void aNewWeeklyGame_hasItsGamesOfTheNextTwoWeeks_privateAndWithoutAnOwner() {
        String seriesId = weekly("places: 4");

        assertThat(gamesOf(seriesId))
                .extracting(game -> game.get("localStart"))
                .containsExactly(tomorrow + "T19:00", tomorrow.plusWeeks(1) + "T19:00");
        assertThat(gamesOf(seriesId))
                .allSatisfy(game -> assertThat(game)
                        .containsEntry("visibility", "PRIVATE")
                        .containsEntry("gameStatus", "SCHEDULED")
                        .containsEntry("places", 4)
                        .containsEntry("members", Map.of("edges", List.of())));
    }

    @Test
    void aGameEverySecondWeek_hasOneGame() {
        assertThat(datesOf(weekly("everyWeeks: 2"))).containsExactly(tomorrow);
    }

    @Test
    void theJobRunAgain_makesNoGameTwice() {
        String seriesId = weekly("places: 4");
        List<String> games = groups.comingGames(seriesId);

        makeAhead(seriesId);
        makeAhead(seriesId);

        assertThat(groups.comingGames(seriesId)).isEqualTo(games);
    }

    @Test
    void twoServersAtOnce_makeEachGameOnce() throws Exception {
        String seriesId = weeklyWithOnlyItsFirstGame();

        whileTheSeriesIsBusy(seriesId, () -> makeAhead(seriesId), () -> makeAhead(seriesId));

        assertThat(datesOf(seriesId)).containsExactly(tomorrow, tomorrow.plusWeeks(1));
    }

    @Test
    void theRunThatEndsFirst_getsNoMoreGames_andAGameThatWasMadeFirstStays() throws Exception {
        String endedFirst = weeklyWithOnlyItsFirstGame();
        String madeFirst = weeklyWithOnlyItsFirstGame();

        assertThat(whileTheSeriesIsBusy(
                        endedFirst,
                        () -> mutationTypename(admin, endOn(tomorrow, endedFirst)),
                        () -> makeAhead(endedFirst)))
                .containsExactly("EndGameSeriesResponse", "made");
        assertThat(whileTheSeriesIsBusy(
                        madeFirst,
                        () -> makeAhead(madeFirst),
                        () -> mutationTypename(admin, endOn(tomorrow, madeFirst))))
                .containsExactly("made", "EndGameSeriesResponse");

        assertThat(datesOf(endedFirst)).containsExactly(tomorrow);
        assertThat(datesOf(madeFirst)).containsExactly(tomorrow, tomorrow.plusWeeks(1));
    }

    @Test
    void aSkippedDate_getsNoGame_untilItIsPossibleAgain() {
        LocalDate skipped = tomorrow.plusWeeks(1);
        String seriesId = weekly("lastDay: \"%s\"".formatted(tomorrow));
        String date = "(input: { seriesId: %s, date: \"%s\" })".formatted(seriesId, skipped);
        assertThat(mutationTypename(admin, "addGameSeriesSkipDate" + date)).isEqualTo("AddGameSeriesSkipDateResponse");

        assertThat(mutationTypename(admin, endOn(skipped, seriesId))).isEqualTo("EndGameSeriesResponse");
        assertThat(datesOf(seriesId)).containsExactly(tomorrow);

        assertThat(mutationTypename(admin, "removeGameSeriesSkipDate" + date))
                .isEqualTo("RemoveGameSeriesSkipDateResponse");
        assertThat(datesOf(seriesId)).containsExactly(tomorrow, skipped);
        assertThat(mutationTypename(admin, "addGameSeriesSkipDate" + date))
                .isEqualTo("OccurrenceAlreadyMaterializedError");
    }

    @Test
    void aCancelledGame_isNotMadeAgain_andAGameMovedToTheNextDay_leavesNoSecondOne() {
        String seriesId = weekly("places: 4");
        List<String> games = groups.comingGames(seriesId);
        assertThat(mutationTypename(admin, "cancelGame(input: { gameId: %s })".formatted(games.getFirst())))
                .isEqualTo("CancelGameResponse");
        assertThat(mutationTypename(
                        admin,
                        "updateGame(input: { id: %s, localStart: \"%sT19:00\" })"
                                .formatted(games.getLast(), tomorrow.plusDays(8))))
                .isEqualTo("UpdateGameResponse");

        makeAhead(seriesId);

        assertThat(groups.comingGames(seriesId)).isEqualTo(games);
        assertThat(datesOf(seriesId)).containsExactly(tomorrow, tomorrow.plusDays(8));
        assertThat(gamesOf(seriesId).getFirst()).containsEntry("gameStatus", "CANCELLED");
    }

    @Test
    void aDate_isOneEntryInTheCalendar_beforeItsGameIsMade_withIt_andOnceItStarted() {
        String seriesId = weekly("places: 4");
        String gameId = groups.firstGameOwnedBy(admin.id(), seriesId);
        String uid = "\r\nUID:series-%s-%s@sports-playground.fyi\r\n".formatted(seriesId, tomorrow);
        String calendar = groupFeedPath(admin.tester(), groupId);
        assertThat(http("GET", calendar).body()).containsOnlyOnce(uid).contains("/game/" + gameId + "\r\n");

        assertThat(mutationTypename(admin, "deleteGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("DeleteGameResponse");
        assertThat(http("GET", calendar).body()).containsOnlyOnce(uid).doesNotContain("/game/" + gameId + "\r\n");

        makeAhead(seriesId);
        String madeAgain = groups.firstGame(seriesId);
        assertThat(madeAgain).isNotEqualTo(gameId);
        assertThat(http("GET", calendar).body()).containsOnlyOnce(uid).contains("/game/" + madeAgain + "\r\n");

        assertThat(mutationTypename(admin, "startGame(input: { id: %s })".formatted(madeAgain)))
                .isEqualTo("StartGameResponse");
        assertThat(http("GET", calendar).body()).containsOnlyOnce(uid);
    }

    @Test
    void fourPeopleWhoSayIn_areAllInAWeeklySinglesGame_withoutSides() {
        String gameId = groups.comingGames(weekly("name: \"Singles\"")).getLast();

        fourPeople().forEach(person -> says(person, sayIn(gameId)));

        assertThat(playersOf(gameId)).isEqualTo(Map.of("in", 4, "waiting", 0, "withoutSide", 4));
    }

    @Test
    void whoMovesUpFromTheWaitingListOfAWeeklySinglesGame_isInWithoutASide() {
        String gameId = groups.comingGames(weekly("places: 3")).getLast();
        List<Account> people = fourPeople();
        people.forEach(person -> says(person, sayIn(gameId)));
        assertThat(playersOf(gameId)).isEqualTo(Map.of("in", 3, "waiting", 1, "withoutSide", 3));

        says(people.getFirst(), sayCannot(gameId));

        assertThat(playersOf(gameId)).isEqualTo(Map.of("in", 3, "waiting", 0, "withoutSide", 3));
    }

    @Test
    void theComingGames_costTheSameForOneSeriesAndForMany() {
        weekly("places: 4");
        long forOne = statementsOfTheGroupsSeries(1);
        for (int more = 0; more < 3; more++) {
            weekly("places: 4");
        }

        assertThat(statementsOfTheGroupsSeries(4)).isEqualTo(forOne);
    }

    private long statementsOfTheGroupsSeries(int series) {
        return StatementCounter.preparedStatements(() -> admin.tester()
                        .document("""
                                query { group(id: %s) { gameSeries(first: 10) { edges { node { comingGames { id } } } } } }
                                """.formatted(groupId))
                        .execute()
                        .path("group.gameSeries.edges[*].node.comingGames[*].id")
                        .entityList(String.class)
                        .hasSize(2 * series))
                .count();
    }

    private String weekly(String otherFields) {
        LocalDateTime firstStart = tomorrow.atTime(LocalTime.of(19, 0));
        return groups.createSeries(GroupTestFixtures.weeklyFrom(
                groupId, firstStart, "gameDefaults: %s, %s".formatted(TENNIS_SINGLES, otherFields)));
    }

    /** As on the morning a new date has come within two weeks, before the job has run. */
    private String weeklyWithOnlyItsFirstGame() {
        String seriesId = weekly("lastDay: \"%s\"".formatted(tomorrow));
        jdbcTemplate.update("UPDATE game_series SET last_day = NULL WHERE id = ?", Long.valueOf(seriesId));
        return seriesId;
    }

    private String makeAhead(String seriesId) {
        seriesGames.makeAhead(Long.valueOf(seriesId));
        return "made";
    }

    private static String endOn(LocalDate lastDay, String seriesId) {
        return "endGameSeries(seriesId: %s, lastDay: \"%s\")".formatted(seriesId, lastDay);
    }

    private List<String> whileTheSeriesIsBusy(String seriesId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "series",
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM game_series WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(seriesId)))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private List<LocalDate> datesOf(String seriesId) {
        return gamesOf(seriesId).stream()
                .map(game ->
                        LocalDateTime.parse((String) game.get("localStart")).toLocalDate())
                .toList();
    }

    private List<Map<String, Object>> gamesOf(String seriesId) {
        return admin.tester()
                .document("""
                        query { group(id: %s) { series(id: %s) { comingGames {
                          localStart visibility gameStatus places members(first: 5) { edges { node { id } } }
                        } } } }
                        """.formatted(groupId, seriesId))
                .execute()
                .path("group.series.comingGames")
                .entityList(MAP)
                .get();
    }

    private List<Account> fourPeople() {
        List<Account> people = new ArrayList<>();
        Stream.of("ann", "ben", "cat", "dan").forEach(name -> {
            Account person = account("series-games-" + name + "-" + UUID.randomUUID());
            groups.addMember(groupId, person.tester(), person.id());
            people.add(person);
        });
        return people;
    }

    private static void says(Account person, String answer) {
        assertThat(mutationTypename(person, answer)).isEqualTo(ANSWERED);
    }

    private Map<String, Integer> playersOf(String gameId) {
        Map<String, Object> answers = map(field(
                        body(
                                admin,
                                RosterQueries.ofGame(
                                        gameId, "answers { count { in } waitingCount withoutSide { answer } }")),
                        "game")
                .get("answers"));
        return Map.of(
                "in", (Integer) map(answers.get("count")).get("in"),
                "waiting", (Integer) answers.get("waitingCount"),
                "withoutSide", listOf(answers.get("withoutSide")).size());
    }
}
