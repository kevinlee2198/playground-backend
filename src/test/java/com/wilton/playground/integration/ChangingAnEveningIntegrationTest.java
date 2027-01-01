package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

class ChangingAnEveningIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String CANCELLED = "CancelGamesResponse";
    private static final String MOVED = "MoveGamesResponse";
    private static final String REFUSED = "RefusedError";
    private static final String INPUT = "InputError";
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    private Account admin;
    private LeagueTestFixtures leagues;
    private String leagueId;
    private String season;
    private String reds;
    private String blues;
    private LocalDate evening;
    private String early;
    private String late;

    @BeforeEach
    void anEveningOfTwoGames() {
        admin = account("evening-admin");
        leagues = new LeagueTestFixtures(admin.tester());
        leagueId = leagues.createLeague(null, "Hoops", "PUBLIC");
        season = leagues.createSeason(leagueId);
        reds = leagues.createTeam(season, "Reds");
        blues = leagues.createTeam(season, "Blues");
        evening = LocalDate.now(NEW_YORK).plusDays(7);
        early = gameAt(evening.atTime(19, 0));
        late = gameAt(evening.atTime(20, 30));
    }

    @Nested
    class Cancelling {

        @Test
        void cancelsEveryGame_withTheReason_andLeavesTheAnswers() {
            Account red = player("evening-red", reds);
            assertThat(mutationTypename(red, sayIn(early))).isEqualTo(RosterMutations.ANSWERED);

            Map<String, Object> answer = mutation(
                    admin,
                    "cancelGames(input: { gameIds: [%s, %s], reason: \" The gym is flooded \" })"
                            .formatted(early, late),
                    "... on CancelGamesResponse { season { id } }");

            assertThat(answer).containsEntry("season", Map.of("id", season));
            assertThat(List.of(early, late))
                    .allSatisfy(game -> assertThat(rowOf(game))
                            .containsEntry("game_status", "CANCELLED")
                            .containsEntry("cancel_note", "The gym is flooded"));
            assertThat(answersOf(early)).containsExactly(Map.entry(red.id(), "IN"));
            assertThat(toldWith("GAME_CANCELLED")).isEmpty();
        }

        @Test
        void aGameWhoseStartHasPassed_butThatNobodyStarted_canStillBeCancelled() {
            rosters.letTheStartPass(early);

            assertThat(mutationTypename(admin, cancel(early))).isEqualTo(CANCELLED);

            assertThat(statusOf(early)).isEqualTo("CANCELLED");
        }

        @Test
        void twoOrganizersCancelAtOnce_bothSucceed_andThePlayersAreToldOnce() throws Exception {
            Account other = member("evening-organizer");
            leagues.changeRole(leagueId, other.id(), "ADMIN");
            Account red = player("evening-red", reds);

            assertThat(whileTheSeasonIsHeld(
                            () -> mutationTypename(admin, cancel(early, late)),
                            () -> mutationTypename(other, cancel(early, late))))
                    .containsExactly(CANCELLED, CANCELLED);

            assertThat(toldWith("GAMES_CHANGED")).containsExactly(red.id());
        }

        @ParameterizedTest
        @EnumSource(names = {"STARTED", "OVER"})
        void oneThatHasStartedOrIsOver_refusesAll(Changed changed) {
            bringTo(changed, late);
            String before = statusOf(late);

            assertThat(mutationTypename(admin, cancel(early, late))).isEqualTo(REFUSED);

            assertThat(statusOf(early)).isEqualTo("SCHEDULED");
            assertThat(statusOf(late)).isEqualTo(before);
        }

        @Test
        void aGameStartedMeanwhile_refusesTheWholeEvening() throws Exception {
            rosters.letTheStartPass(late);

            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(late))) {
                assertThat(gate.runInQueueOrder(
                                () -> mutationTypename(admin, start(late)),
                                () -> mutationTypename(admin, cancel(early, late))))
                        .containsExactly("StartGameResponse", REFUSED);
            }

            assertThat(statusOf(early)).isEqualTo("SCHEDULED");
            assertThat(statusOf(late)).isEqualTo("IN_PROGRESS");
        }
    }

    @Nested
    class Moving {

        @Test
        void keepsClockTimeAndPlace_overAClockChange_andAsksEverybodyAgain() {
            Account red = player("evening-red", reds);
            Account blue = player("evening-blue", blues);
            leagues.addPlayerToTeam(blues, leagues.addTypedName(leagueId, "Typed Tess"));
            assertThat(mutationTypename(red, sayIn(early))).isEqualTo(RosterMutations.ANSWERED);
            assertThat(mutationTypename(blue, sayCannot(early))).isEqualTo(RosterMutations.ANSWERED);
            jdbcTemplate.update(
                    "UPDATE game SET place_name = 'Beach Hall', court = 'Court 3',"
                            + " end_date = start_date + INTERVAL '90 minutes' WHERE id = ?",
                    Long.valueOf(early));
            LocalDate afterTheClocksChange = NEW_YORK.getRules()
                    .nextTransition(evening.atTime(19, 0).atZone(NEW_YORK).toInstant())
                    .getDateTimeAfter()
                    .toLocalDate()
                    .plusDays(1);

            Map<String, Object> answer = mutation(
                    admin, move(afterTheClocksChange, early, late), "... on MoveGamesResponse { season { id } }");

            assertThat(answer).containsEntry("season", Map.of("id", season));
            assertThat(rowOf(early))
                    .containsEntry("starts", afterTheClocksChange + "T19:00")
                    .containsEntry("ends", afterTheClocksChange + "T20:30")
                    .containsEntry("place_name", "Beach Hall")
                    .containsEntry("court", "Court 3");
            assertThat(rowOf(late)).containsEntry("starts", afterTheClocksChange + "T20:30");
            assertThat(answersOf(early))
                    .containsOnlyKeys(red.id(), blue.id())
                    .containsEntry(red.id(), null)
                    .containsEntry(blue.id(), null);
            assertThat(toldWith("GAME_RESCHEDULED")).isEmpty();
        }

        @Test
        void anEveningCancelledYesterday_isOnAgain_withWhoIsOnTheTeamsNow() {
            Account stays = player("evening-stays", reds);
            assertThat(mutationTypename(stays, sayIn(early))).isEqualTo(RosterMutations.ANSWERED);
            assertThat(mutationTypename(admin, cancel(early, late))).isEqualTo(CANCELLED);
            setBackToYesterday();
            Account joins = player("evening-joins", blues);
            assertThat(answersOf(early)).containsOnlyKeys(stays.id());

            assertThat(mutationTypename(admin, move(evening, early, late))).isEqualTo(MOVED);

            assertThat(rowOf(early))
                    .containsEntry("game_status", "SCHEDULED")
                    .containsEntry("cancel_note", null)
                    .containsEntry("starts", evening + "T19:00");
            assertThat(rowOf(late)).containsEntry("starts", evening + "T20:30");
            assertThat(answersOf(early))
                    .containsOnlyKeys(stays.id(), joins.id())
                    .containsEntry(stays.id(), null);
            assertThat(toldWith("GAME_RESUMED")).isEmpty();
        }

        @Test
        void aCancelledEveningOnItsOwnDay_isOnAgain_andKeepsTheAnswers() {
            Account red = player("evening-red", reds);
            assertThat(mutationTypename(red, sayIn(early))).isEqualTo(RosterMutations.ANSWERED);
            assertThat(mutationTypename(admin, cancel(early, late))).isEqualTo(CANCELLED);
            assertThat(statusOf(early)).isEqualTo("CANCELLED");

            assertThat(mutationTypename(admin, move(evening, early, late))).isEqualTo(MOVED);

            assertThat(rowOf(early))
                    .containsEntry("game_status", "SCHEDULED")
                    .containsEntry("starts", evening + "T19:00");
            assertThat(answersOf(early)).containsExactly(Map.entry(red.id(), "IN"));
        }

        @Test
        void onAgainOnItsOwnDay_isNotAskedAboutASecondTime() {
            LocalDateTime inTwoDays = LocalDateTime.now(NEW_YORK).plusDays(2);
            String game = gameAt(inTwoDays);
            jdbcTemplate.update(
                    "INSERT INTO game_reminder_sent (game_id, kind) VALUES (?, 'QUESTION')", Long.valueOf(game));
            assertThat(mutationTypename(admin, cancel(game))).isEqualTo(CANCELLED);

            assertThat(mutationTypename(admin, move(inTwoDays.toLocalDate(), game)))
                    .isEqualTo(MOVED);

            assertThat(remindersOf(game)).containsExactly("QUESTION");
        }

        @Test
        void aPlannedEveningOnItsOwnDay_changesNothing() {
            LocalDateTime inTwoDays = LocalDateTime.now(NEW_YORK).plusDays(2);
            String game = gameAt(inTwoDays);
            long revision = gameRevision(admin.tester(), game);

            assertThat(mutationTypename(admin, move(inTwoDays.toLocalDate(), game)))
                    .isEqualTo(MOVED);

            assertThat(gameRevision(admin.tester(), game)).isEqualTo(revision);
            assertThat(remindersOf(game)).isEmpty();
        }

        @Test
        void aCancelledGameWhoseScoreWasObjectedTo_isOnAgain() {
            Account red = player("evening-red", reds);
            Account blue = player("evening-blue", blues);
            rosters.letTheStartPass(late);
            String score = LeagueTestFixtures.report(
                    late, leagues.sideId(late, "Reds"), 50, leagues.sideId(late, "Blues"), 40);
            assertThat(mutationTypename(red, score)).isEqualTo("ReportGameResultResponse");
            assertThat(mutationTypename(blue, LeagueTestFixtures.dispute(late))).isEqualTo("DisputeGameResultResponse");
            assertThat(mutationTypename(admin, cancel(late))).isEqualTo(CANCELLED);

            assertThat(mutationTypename(admin, move(evening, late))).isEqualTo(MOVED);

            assertThat(statusOf(late)).isEqualTo("SCHEDULED");
        }

        @Test
        void aGameOnAnotherEvening_refusesAll() {
            String nextEvening = gameAt(evening.plusDays(1).atTime(19, 0));

            assertThat(mutationTypename(admin, move(evening.plusDays(3), early, nextEvening)))
                    .isEqualTo(REFUSED);

            assertThat(rowOf(early)).containsEntry("starts", evening + "T19:00");
        }

        @ParameterizedTest
        @EnumSource(names = {"STARTED", "OVER"})
        void oneThatHasStartedOrIsOver_refusesAll(Changed changed) {
            bringTo(changed, late);
            jdbcTemplate.update(
                    "UPDATE game SET start_date = (SELECT start_date FROM game WHERE id = ?) WHERE id = ?",
                    Long.valueOf(late),
                    Long.valueOf(early));

            assertThat(mutationTypename(admin, move(evening.plusDays(3), early, late)))
                    .isEqualTo(REFUSED);

            assertThat(rowOf(early).get("starts")).isNotEqualTo(evening.plusDays(3) + "T19:00");
        }

        @Test
        void oneWithANumber_refusesAll_alsoToAnEarlierDay() {
            Account red = player("evening-red", reds);
            rosters.enterAssists(rosters.placeOf(late, red.id()), 2);

            assertThat(mutationTypename(admin, move(evening.plusDays(3), early, late)))
                    .isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, move(evening.minusDays(3), early, late)))
                    .isEqualTo(REFUSED);

            assertThat(rowOf(early)).containsEntry("starts", evening + "T19:00");
        }

        @Test
        void aDayInThePast_isToBeFixed_alsoForACancelledEvening() {
            LocalDate yesterday = LocalDate.now(NEW_YORK).minusDays(1);
            assertThat(mutationTypename(admin, move(yesterday, early, late))).isEqualTo(INPUT);
            assertThat(rowOf(early)).containsEntry("starts", evening + "T19:00");

            assertThat(mutationTypename(admin, cancel(early, late))).isEqualTo(CANCELLED);
            assertThat(mutationTypename(admin, move(yesterday, early, late))).isEqualTo(INPUT);
            setBackToYesterday();
            assertThat(mutationTypename(admin, move(evening.minusDays(8), early, late)))
                    .isEqualTo(INPUT);

            assertThat(statusOf(early)).isEqualTo("CANCELLED");
        }

        @Test
        void toTomorrow_countsAsReminded_andToALaterDay_doesNot() {
            LocalDateTime soon = LocalDateTime.now(NEW_YORK).plusHours(23);
            String game = gameAt(soon.plusDays(3));

            assertThat(mutationTypename(admin, move(soon.toLocalDate(), game))).isEqualTo(MOVED);
            assertThat(remindersOf(game)).contains("DAY_BEFORE");

            assertThat(mutationTypename(admin, move(evening, game))).isEqualTo(MOVED);
            assertThat(remindersOf(game)).isEmpty();
        }

        @Test
        void aScheduleTakenBackMeanwhile_refusesTheMove() throws Exception {
            assertThat(whileTheSeasonIsHeld(
                            () -> mutationTypename(admin, "takeBackSchedule(seasonId: %s)".formatted(season)),
                            () -> mutationTypename(admin, move(evening.plusDays(3), early, late))))
                    .containsExactly("TakeBackScheduleResponse", REFUSED);

            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game", Long.class))
                    .isZero();
        }
    }

    @Test
    void gamesOfTwoSeasons_ofNone_orThatAreGone_areRefused() {
        String autumn = leagues.createSeason(leagueId, "Autumn");
        String elsewhere = leagues.scheduleGame(
                autumn,
                leagues.createTeam(autumn, "Greens"),
                leagues.createTeam(autumn, "Whites"),
                "PUBLIC",
                evening.atTime(19, 0).atZone(NEW_YORK).toInstant());
        String pickup = plannedTeams(admin, "basketball", "{ format: FIVE_ON_FIVE }", "PUBLIC")
                .gameId();

        for (String other : List.of(elsewhere, pickup, "999999999")) {
            assertThat(mutationTypename(admin, cancel(early, other))).isEqualTo(REFUSED);
            assertThat(mutationTypename(admin, move(evening.plusDays(3), early, other)))
                    .isEqualTo(REFUSED);
        }
        assertThat(rowOf(early)).containsEntry("game_status", "SCHEDULED").containsEntry("starts", evening + "T19:00");
    }

    @Test
    void noGameOrTooMany_isToBeFixed() {
        LocalDate day = evening.plusDays(3);

        assertThat(mutationTypename(admin, cancel())).isEqualTo(INPUT);
        assertThat(mutationTypename(admin, move(day))).isEqualTo(INPUT);
        assertThat(mutationTypename(admin, cancel(earlyTimes(101)))).isEqualTo(INPUT);
        assertThat(mutationTypename(admin, move(day, earlyTimes(51)))).isEqualTo(INPUT);

        assertThat(rowOf(early)).containsEntry("game_status", "SCHEDULED").containsEntry("starts", evening + "T19:00");
    }

    private String[] earlyTimes(int times) {
        return Collections.nCopies(times, early).toArray(String[]::new);
    }

    private enum Outsider {
        STRANGER,
        MEMBER,
        SCOREKEEPER,
        CAPTAIN
    }

    @ParameterizedTest
    @EnumSource
    void onlyOrganizers_cancelAndMove(Outsider outsider) {
        Account caller = outsider == Outsider.STRANGER ? account("evening-outsider") : member("evening-outsider");
        if (outsider == Outsider.SCOREKEEPER) {
            leagues.changeRole(leagueId, caller.id(), "SCOREKEEPER");
        } else if (outsider == Outsider.CAPTAIN) {
            leagues.rosterAndCaptain(reds, leagues.memberId(leagueId, caller.id()), caller.id());
        }

        assertThat(mutationTypename(caller, cancel(early, late))).isEqualTo(REFUSED);
        assertThat(mutationTypename(caller, move(evening.plusDays(3), early, late)))
                .isEqualTo(REFUSED);

        assertThat(rowOf(early)).containsEntry("game_status", "SCHEDULED").containsEntry("starts", evening + "T19:00");
    }

    @Test
    void onceTheLeagueIsArchived_itsCancelledEveningStaysCancelled() {
        assertThat(mutationTypename(admin, "archiveLeague(leagueId: %s)".formatted(leagueId)))
                .isEqualTo("ArchiveLeagueResponse");

        assertThat(mutationTypename(admin, cancel(early, late))).isEqualTo(REFUSED);
        assertThat(mutationTypename(admin, move(evening.plusDays(3), early, late)))
                .isEqualTo(REFUSED);

        assertThat(statusOf(early)).isEqualTo("CANCELLED");
    }

    private enum Changed {
        STARTED,
        OVER
    }

    private void bringTo(Changed changed, String game) {
        String act =
                switch (changed) {
                    case STARTED -> {
                        rosters.letTheStartPass(game);
                        yield start(game);
                    }
                    case OVER -> LeagueTestFixtures.forfeit(game, leagues.sideId(game, "Reds"));
                };
        assertThat(mutationTypename(admin, act)).endsWith("Response");
    }

    private static String start(String game) {
        return "startGame(input: { id: %s })".formatted(game);
    }

    private static String cancel(String... games) {
        return "cancelGames(input: { gameIds: [%s] })".formatted(String.join(", ", games));
    }

    private static String move(LocalDate day, String... games) {
        return "moveGames(input: { gameIds: [%s], toDate: \"%s\" })".formatted(String.join(", ", games), day);
    }

    private String gameAt(LocalDateTime start) {
        return leagues.scheduleGame(
                season, reds, blues, "PUBLIC", start.atZone(NEW_YORK).toInstant());
    }

    private void setBackToYesterday() {
        jdbcTemplate.update("UPDATE game SET start_date ="
                + " (start_date AT TIME ZONE time_zone - INTERVAL '8 days') AT TIME ZONE time_zone");
    }

    private Account member(String sub) {
        Account account = account(sub);
        leagues.addMember(leagueId, account.tester(), account.id());
        return account;
    }

    private Account player(String sub, String team) {
        Account account = member(sub);
        leagues.addPlayerToTeam(team, leagues.memberId(leagueId, account.id()));
        return account;
    }

    private Map<String, Object> rowOf(String game) {
        return jdbcTemplate.queryForMap("""
                SELECT game_status, cancel_note, place_name, court,
                       to_char(start_date AT TIME ZONE time_zone, 'YYYY-MM-DD"T"HH24:MI') AS starts,
                       to_char(end_date AT TIME ZONE time_zone, 'YYYY-MM-DD"T"HH24:MI') AS ends
                FROM game WHERE id = ?""", Long.valueOf(game));
    }

    private String statusOf(String game) {
        return (String) rowOf(game).get("game_status");
    }

    private List<String> remindersOf(String game) {
        return jdbcTemplate.queryForList(
                "SELECT kind FROM game_reminder_sent WHERE game_id = ?", String.class, Long.valueOf(game));
    }

    private List<String> whileTheSeasonIsHeld(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = GameRowLockGate.holding(
                transactionManager,
                jdbcTemplate,
                "Season " + season,
                () -> jdbcTemplate.queryForObject(
                        "SELECT id FROM season WHERE id = ? FOR UPDATE", Long.class, Long.valueOf(season)))) {
            return gate.runInQueueOrder(first, second, () -> gate.awaitWaitersOn("from season where id", 2));
        }
    }
}
