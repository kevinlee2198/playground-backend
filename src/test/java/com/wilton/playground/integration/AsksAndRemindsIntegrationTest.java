package com.wilton.playground.integration;

import static com.wilton.playground.integration.RosterMutations.addGuestToSingles;
import static com.wilton.playground.integration.RosterMutations.sayCannot;
import static com.wilton.playground.integration.RosterMutations.sayIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameReminders;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AsksAndRemindsIntegrationTest extends AbstractSeriesIntegrationTest {

    private static final Duration THREE_DAYS = Duration.ofHours(72);
    private static final Duration ONE_DAY = Duration.ofHours(24);
    private static final Duration ONE_RUN = Duration.ofMinutes(15);

    @Autowired
    private GameReminders gameReminders;

    @Autowired
    private GameRepository gameRepository;

    private Account ann;
    private Account ben;
    private Account cat;

    @BeforeEach
    void setUpMembers() {
        ann = member("ann");
        ben = member("ben");
        cat = member("cat");
    }

    @Nested
    class TheQuestion {

        @Test
        void goesOnce_72HoursBefore_toWhoHasNotAnswered() {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));
            says(ben, sayCannot(gameId));

            runBefore(gameId, THREE_DAYS.plusMinutes(1));
            assertThat(asked()).isEmpty();

            runBefore(gameId, THREE_DAYS);
            assertThat(asked()).containsExactlyElementsOf(ids(admin, cat));

            runBefore(gameId, THREE_DAYS.minus(ONE_RUN));
            runBefore(gameId, ONE_DAY);
            assertThat(asked()).containsExactlyElementsOf(ids(admin, cat));
        }

        @Test
        void waitsUntilAPlaceIsFree_whileTheGameIsFull() {
            String gameId = gameNextWeek("places: 1");
            says(ann, sayIn(gameId));

            runBefore(gameId, THREE_DAYS);
            assertThat(asked()).isEmpty();

            says(ann, sayCannot(gameId));
            runBefore(gameId, THREE_DAYS.minus(ONE_RUN));
            assertThat(asked()).containsExactlyElementsOf(ids(admin, ben, cat));
        }

        @Test
        void doesNotGoToWhoWasInvitedToThisGame_norToWhoLeftTheGroup() {
            Account eve = account("asks-eve");
            String gameId = gameNextWeek("places: 4");
            invite(eve, gameId);
            does(admin, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, cat.id()));
            groups.removeMember(groupId, ben.id());

            runBefore(gameId, THREE_DAYS);

            assertThat(asked()).containsExactlyElementsOf(ids(admin, ann));
        }

        @Test
        void ofAGameMadeTwoDaysBefore_goesAtOnce_andWhoIsInIsStillReminded() {
            String gameId = gameIn(Duration.ofHours(47));
            says(ann, sayIn(gameId));

            run(Instant.now());
            assertThat(asked()).containsExactlyElementsOf(ids(admin, ben, cat));
            assertThat(reminded()).isEmpty();

            runBefore(gameId, ONE_DAY);
            assertThat(reminded()).containsExactlyElementsOf(ids(ann));
        }

        @Test
        void ofAGameMade20HoursBefore_goesAtOnce_andNobodyIsReminded() {
            String gameId = gameIn(Duration.ofHours(20));
            says(ann, sayIn(gameId));

            run(Instant.now());
            runBefore(gameId, Duration.ofHours(1));

            assertThat(asked()).containsExactlyElementsOf(ids(admin, ben, cat));
            assertThat(reminded()).isEmpty();
        }
    }

    @Nested
    class TheReminder {

        @Test
        void goesOnce_theDayBefore_toWhoIsIn() {
            String gameId = gameNextWeek("places: 1");
            says(ann, sayIn(gameId));
            says(ben, sayIn(gameId));
            says(cat, sayCannot(gameId));

            runBefore(gameId, ONE_DAY.plusMinutes(1));
            assertThat(reminded()).isEmpty();

            runBefore(gameId, ONE_DAY);
            runBefore(gameId, ONE_DAY.minus(ONE_RUN));
            assertThat(reminded()).containsExactlyElementsOf(ids(ann));
        }

        @Test
        void ofAPickupGame_goesToItsPlayers_butNotToTheGuestOneOfThemBrings() {
            String gameId = comingGame(admin, TENNIS_SINGLES, "PRIVATE", Duration.ofDays(8), 4);
            does(admin, "sendGameInvitations(input: { gameId: %s, userIds: [%d] })".formatted(gameId, ann.id()));
            says(ann, sayIn(gameId));
            does(ann, addGuestToSingles(gameId, "Dave"));

            runBefore(gameId, ONE_DAY);

            assertThat(reminded()).containsExactlyElementsOf(ids(ann));
        }
    }

    @Nested
    class AnotherStart {

        @Test
        void onADay48HoursAway_isOneMessage_notTwo() {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));

            move(gameId, LocalDateTime.now(NEW_YORK).plusHours(47).truncatedTo(ChronoUnit.MINUTES));
            run(Instant.now());

            assertThat(toldWith("GAME_RESCHEDULED")).containsExactlyElementsOf(ids(ann, ben, cat));
            assertThat(asked()).isEmpty();
        }

        @Test
        void onAnotherDayAndBack_isAskedAndRemindedAgain() {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));
            runBefore(gameId, ONE_DAY);
            assertThat(asked()).containsExactlyElementsOf(ids(admin, ben, cat));
            LocalDateTime planned = localStart(gameId);

            move(gameId, planned.plusDays(1));
            move(gameId, planned);
            says(ann, sayIn(gameId));
            runBefore(gameId, ONE_DAY);

            assertThat(asked()).containsExactlyElementsOf(ids(admin, admin, ben, ben, cat, cat));
            assertThat(reminded()).containsExactlyElementsOf(ids(ann, ann));
        }

        @Test
        void anHourLater_asksAndRemindsNobodyAgain() {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));
            runBefore(gameId, ONE_DAY);

            move(gameId, localStart(gameId).plusHours(1));
            runBefore(gameId, ONE_DAY);

            assertThat(asked()).containsExactlyElementsOf(ids(admin, ben, cat));
            assertThat(reminded()).containsExactlyElementsOf(ids(ann));
        }
    }

    @Nested
    class ACancelledGame {

        @Test
        void asksAndRemindsNobody() {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));
            does(admin, cancel(gameId));

            runBefore(gameId, ONE_DAY);

            assertThat(asked()).isEmpty();
            assertThat(reminded()).isEmpty();
        }

        @Test
        void onAfterAllTwoDaysBefore_doesNotAskOnTopOfThatMessage_andRemindsTheDayBefore() {
            String gameId = gameIn(Duration.ofHours(47));
            says(ann, sayIn(gameId));
            does(admin, cancel(gameId));
            does(admin, "resumeGame(input: { gameId: %s })".formatted(gameId));

            run(Instant.now());
            assertThat(toldWith("GAME_RESUMED")).containsExactlyElementsOf(ids(ann, ben, cat));
            assertThat(asked()).isEmpty();

            runBefore(gameId, ONE_DAY);
            assertThat(asked()).isEmpty();
            assertThat(reminded()).containsExactlyElementsOf(ids(ann));
        }
    }

    @Nested
    class TwoThingsAtOnce {

        @Test
        void aMoveJustBeforeTheReminder_soTheQuestionOfTheNewDayGoesOutInstead() throws Exception {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));
            Instant oldLine = startOf(gameId).minus(ONE_DAY);

            assertThat(whileTheGameIsBusy(
                            gameId,
                            () -> mutationTypename(
                                    admin, moveTo(gameId, localStart(gameId).plusDays(1))),
                            () -> remindAt(gameId, oldLine)))
                    .containsExactly("UpdateGameResponse", "true");
            assertThat(reminded()).isEmpty();
            assertThat(asked()).containsExactlyElementsOf(ids(admin, ann, ben, cat));
        }

        @Test
        void aMoveJustAfterTheQuestion_soItGoesOutAgainForTheNewDay() throws Exception {
            String gameId = gameNextWeek("places: 4");
            Instant oldLine = startOf(gameId).minus(THREE_DAYS);
            LocalDateTime nextDay = localStart(gameId).plusDays(1);

            assertThat(whileTheGameIsBusy(
                            gameId,
                            () -> remindAt(gameId, oldLine),
                            () -> mutationTypename(admin, moveTo(gameId, nextDay))))
                    .containsExactly("true", "UpdateGameResponse");
            runBefore(gameId, THREE_DAYS);

            assertThat(asked()).containsExactlyElementsOf(ids(admin, admin, ann, ann, ben, ben, cat, cat));
        }

        @Test
        void aCancellationJustBeforeTheReminder_soNobodyIsReminded() throws Exception {
            String gameId = gameNextWeek("places: 4");
            says(ann, sayIn(gameId));
            Instant line = startOf(gameId).minus(ONE_DAY);

            assertThat(whileTheGameIsBusy(
                            gameId, () -> mutationTypename(admin, cancel(gameId)), () -> remindAt(gameId, line)))
                    .containsExactly("CancelGameResponse", "false");

            assertThat(asked()).isEmpty();
            assertThat(reminded()).isEmpty();
        }

        @Test
        void twoRuns_askOnce() throws Exception {
            String gameId = gameNextWeek("places: 4");
            Instant line = startOf(gameId).minus(THREE_DAYS);

            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
                assertThat(gate.runBothAtOnceInAnyOrder(() -> remindAt(gameId, line), () -> remindAt(gameId, line)))
                        .containsExactlyInAnyOrder("true", "false");
            }

            assertThat(asked()).containsExactlyElementsOf(ids(admin, ann, ben, cat));
        }

        @Test
        void anAnswerThatTakesTheLastPlace_soNobodyIsAsked() throws Exception {
            String gameId = gameNextWeek("places: 1");
            Instant line = startOf(gameId).minus(THREE_DAYS);

            assertThat(whileTheGameIsBusy(
                            gameId, () -> mutationTypename(ann, sayIn(gameId)), () -> remindAt(gameId, line)))
                    .containsExactly("AnswerGameResponse", "false");

            assertThat(asked()).isEmpty();
        }
    }

    @Test
    void aRunThatFails_leavesNoMark_andTheNextOneAsks() {
        String gameId = gameNextWeek("places: 4");
        awaitEventPublicationsDrained();
        Instant line = startOf(gameId).minus(THREE_DAYS);

        jdbcTemplate.execute("ALTER TABLE event_publication ADD CONSTRAINT refuses_reminders"
                + " CHECK (event_type NOT LIKE '%GameReminderDueEvent') NOT VALID");
        try {
            assertThatThrownBy(() -> gameReminders.askAndRemind(Long.valueOf(gameId), line))
                    .isInstanceOf(RuntimeException.class);
        } finally {
            jdbcTemplate.execute("ALTER TABLE event_publication DROP CONSTRAINT refuses_reminders");
        }
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM game_reminder_sent", Long.class))
                .isZero();

        run(line);
        assertThat(asked()).containsExactlyElementsOf(ids(admin, ann, ben, cat));
    }

    @Test
    void theStatementsForOneDueGame_doNotGrowWithTheOtherGames() {
        String first = gameNextWeek("places: 4");
        Instant line = startOf(first).minus(THREE_DAYS);
        List<String> alone = statementsOfTheJob(line);
        awaitEventPublicationsDrained();

        String second = gameNextWeek("places: 4");
        for (int each = 0; each < 5; each++) {
            comingGame(admin, TENNIS_SINGLES, "PUBLIC", Duration.ofDays(20), 4);
            runBefore(comingGame(admin, TENNIS_SINGLES, "PUBLIC", Duration.ofDays(2), 4), THREE_DAYS);
        }
        awaitEventPublicationsDrained();
        assertThat(statementsOfTheJob(startOf(second).minus(THREE_DAYS))).hasSameSizeAs(alone);
    }

    private List<String> statementsOfTheJob(Instant now) {
        String jobThread = Thread.currentThread().getName();
        return StatementCounter.preparedStatements(() -> runJob(now)).statements().stream()
                .filter(statement -> statement.thread().equals(jobThread))
                .map(StatementCounter.Statement::sql)
                .toList();
    }

    private List<Long> asked() {
        return toldWith("GAME_QUESTION");
    }

    private List<Long> reminded() {
        return toldWith("GAME_REMINDER");
    }

    private void runBefore(String gameId, Duration beforeTheStart) {
        run(startOf(gameId).minus(beforeTheStart));
    }

    private void run(Instant now) {
        runJob(now);
        awaitEventPublicationsDrained();
    }

    private void runJob(Instant now) {
        gameReminders.findDueGameIds(now).forEach(gameId -> gameReminders.askAndRemind(gameId, now));
    }

    private String remindAt(String gameId, Instant now) {
        return String.valueOf(gameReminders.askAndRemind(Long.valueOf(gameId), now));
    }

    private Instant startOf(String gameId) {
        return jdbcTemplate
                .queryForObject("SELECT start_date FROM game WHERE id = ?", OffsetDateTime.class, Long.valueOf(gameId))
                .toInstant();
    }

    private LocalDateTime localStart(String gameId) {
        return startOf(gameId).atZone(NEW_YORK).toLocalDateTime();
    }

    private String gameNextWeek(String fields) {
        return onlyGameAt(LocalDate.now(NEW_YORK).plusDays(8).atTime(18, 0), fields);
    }

    private String gameIn(Duration untilTheStart) {
        return onlyGameAt(LocalDateTime.now(NEW_YORK).plus(untilTheStart).truncatedTo(ChronoUnit.MINUTES), "places: 4");
    }

    private String onlyGameAt(LocalDateTime start, String fields) {
        return groups.firstGame(groups.createSeries(GroupTestFixtures.weeklyFrom(
                groupId,
                start,
                "gameDefaults: %s, lastDay: \"%s\", %s".formatted(TENNIS_SINGLES, start.toLocalDate(), fields))));
    }

    private void move(String gameId, LocalDateTime localStart) {
        does(admin, moveTo(gameId, localStart));
    }

    private static String moveTo(String gameId, LocalDateTime localStart) {
        return "updateGame(input: { id: %s, localStart: \"%s\" })".formatted(gameId, localStart);
    }

    private static String cancel(String gameId) {
        return "cancelGame(input: { gameId: %s })".formatted(gameId);
    }

    private List<String> whileTheGameIsBusy(String gameId, Callable<String> first, Callable<String> second)
            throws Exception {
        try (GameRowLockGate gate =
                new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            return gate.runInQueueOrder(first, second);
        }
    }

    private static List<Long> ids(Account... people) {
        return Arrays.stream(people).map(Account::id).sorted().toList();
    }
}
