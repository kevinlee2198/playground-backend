package com.wilton.playground.integration;

import static com.wilton.playground.integration.CalendarFeedUrls.groupFeedPath;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SeriesGamesIntegrationTest extends AbstractSeriesIntegrationTest {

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
    void aRunThatEndsWhileItsGamesAreMade_hasNoGameAfterItsLastDayEitherWay() throws Exception {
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
        assertThat(datesOf(madeFirst)).containsExactly(tomorrow);
    }

    @Test
    void aSkippedDate_getsNoGame_untilItIsPossibleAgain() {
        LocalDate skipped = tomorrow.plusWeeks(1);
        String seriesId = weeklyWithOnlyItsFirstGame();
        String date = "(input: { seriesId: %s, date: \"%s\" })".formatted(seriesId, skipped);
        assertThat(mutationTypename(admin, "addGameSeriesSkipDate" + date)).isEqualTo("AddGameSeriesSkipDateResponse");
        assertThat(mutationTypename(admin, "addGameSeriesSkipDate" + date)).isEqualTo("AddGameSeriesSkipDateResponse");

        assertThat(mutationTypename(admin, endOn(skipped, seriesId))).isEqualTo("EndGameSeriesResponse");
        assertThat(datesOf(seriesId)).containsExactly(tomorrow);

        assertThat(mutationTypename(admin, "removeGameSeriesSkipDate" + date))
                .isEqualTo("RemoveGameSeriesSkipDateResponse");
        assertThat(datesOf(seriesId)).containsExactly(tomorrow, skipped);
        assertThat(mutationTypename(admin, "removeGameSeriesSkipDate" + date))
                .isEqualTo("RemoveGameSeriesSkipDateResponse");
        assertRefused(admin, "addGameSeriesSkipDate" + date);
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
    void aGameStartedBeforeItsDay_isDeletedByAnAdmin_andItsDateGetsANewOneToAnswer() {
        String seriesId = weekly("places: 4");
        Account owner = member("owner");
        Account player = member("player");
        String gameId = groups.firstGameOwnedBy(owner.id(), seriesId);
        says(player, sayIn(gameId));
        assertNobodyDeletes(gameId, admin, owner, player);
        does(admin, "cancelGame(input: { gameId: %s })".formatted(gameId));
        assertNobodyDeletes(gameId, admin, owner, player);
        does(admin, "resumeGame(input: { gameId: %s })".formatted(gameId));

        does(player, "startGame(input: { id: %s })".formatted(gameId));

        assertThat(canDelete(admin, gameId)).isTrue();
        assertThat(canDelete(owner, gameId)).isTrue();
        assertNobodyDeletes(gameId, player);
        does(admin, delete(gameId));
        makeAhead(seriesId);
        String madeAgain = groups.firstGame(seriesId);
        assertThat(madeAgain).isNotEqualTo(gameId);
        assertThat(datesOf(seriesId)).containsExactly(tomorrow, tomorrow.plusWeeks(1));
        assertThat(jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM game_athlete WHERE game_id = ?", Long.class, Long.valueOf(madeAgain)))
                .isZero();
        says(player, sayIn(madeAgain));
    }

    private static void assertNobodyDeletes(String gameId, Account... people) {
        for (Account person : people) {
            assertThat(canDelete(person, gameId)).isFalse();
            assertRefused(person, delete(gameId));
        }
    }

    private static boolean canDelete(Account person, String gameId) {
        return (boolean) field(body(person, RosterQueries.ofGame(gameId, "can(action: DELETE)")), "game")
                .get("can");
    }

    private static String delete(String gameId) {
        return "deleteGame(input: { id: %s })".formatted(gameId);
    }

    @Test
    void aDate_isOneEntryInTheCalendar_beforeItsGameIsMade_withIt_andOnceItStarted() {
        String seriesId = weekly("places: 4");
        String gameId = groups.firstGameOwnedBy(admin.id(), seriesId);
        String uid = "\r\nUID:series-%s-%s@sports-playground.fyi\r\n".formatted(seriesId, tomorrow);
        String calendar = groupFeedPath(admin.tester(), groupId);
        assertThat(http("GET", calendar).body()).containsOnlyOnce(uid).contains("/game/" + gameId + "\r\n");

        jdbcTemplate.update("DELETE FROM game WHERE id = ?", Long.valueOf(gameId));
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
    void theComingGamesAndTheTimeZone_costTheSameForOneSeriesAndForMany() {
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
                                query { group(id: %s) { gameSeries(first: 10) { edges { node {
                                  timeZone comingGames { id }
                                } } } } }
                                """.formatted(groupId))
                        .execute()
                        .path("group.gameSeries.edges[*].node.comingGames[*].id")
                        .entityList(String.class)
                        .hasSize(2 * series))
                .count();
    }

    private List<Account> fourPeople() {
        return Stream.of("ann", "ben", "cat", "dan").map(this::member).toList();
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
