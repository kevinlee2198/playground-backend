package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class GameLockConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final Instant NEW_START = Instant.parse("2030-01-01T18:00:00Z");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester coAdmin;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private LeagueTestFixtures fixtures;

    private String orgId;
    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;
    private String gameId;
    private String homeSideId;
    private String awaySideId;

    @BeforeEach
    void setUp() {
        owner = provisionedTester("glc-owner");
        coAdmin = provisionedTester("glc-co-admin");
        homeCaptain = provisionedTester("glc-home-captain");
        awayCaptain = provisionedTester("glc-away-captain");
        Long coAdminId = getCurrentUserId(coAdmin);
        Long homeId = getCurrentUserId(homeCaptain);
        Long awayId = getCurrentUserId(awayCaptain);
        fixtures = new LeagueTestFixtures(owner);

        orgId = fixtures.createOrganization("Lock Org");
        leagueId = fixtures.createLeague(orgId, "Lock League", "PUBLIC");
        fixtures.addMember(leagueId, coAdmin, coAdminId);
        fixtures.changeRole(leagueId, coAdminId, "ADMIN");
        seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, homeCaptain, homeId);
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, homeId), homeId);
        fixtures.addMember(leagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(bluesId, fixtures.memberId(leagueId, awayId), awayId);
        gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        homeSideId = fixtures.sideId(gameId, "Reds");
        awaySideId = fixtures.sideId(gameId, "Blues");
    }

    @Test
    void reportVsCancel_cancelFirst_noResultRowOnCancelledGame() throws Exception {
        List<String> outcome = race(() -> cancel(), () -> report(homeCaptain));

        assertThat(outcome).containsExactly("CancelGameResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(resultRows()).isZero();
        assertThat(scoreRows()).isZero();
    }

    @Test
    void reportVsCancel_reportFirst_theGameIsOver() throws Exception {
        List<String> outcome = race(() -> report(homeCaptain), () -> cancel());

        assertThat(outcome).containsExactly("ReportGameResultResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("COMPLETE");
        assertThat(resultRows()).isOne();
    }

    @Test
    void bothTeamsReportAtOnce_theSecondWaits_andTheFirstIsObjectedTo() throws Exception {
        List<String> outcome = race(() -> report(homeCaptain, 5, 1), () -> report(awayCaptain, 1, 5));

        assertThat(outcome).containsExactly("ReportGameResultResponse", "ReportGameResultResponse");
        assertThat(waitsFor(awaySideId)).isTrue();
        assertThat(pointsOfTheHomeTeam()).containsExactly(1);
    }

    @Test
    void bothTeamsReportAtOnce_theOtherWayRound() throws Exception {
        List<String> outcome = race(() -> report(awayCaptain, 1, 5), () -> report(homeCaptain, 5, 1));

        assertThat(outcome).containsExactly("ReportGameResultResponse", "ReportGameResultResponse");
        assertThat(waitsFor(homeSideId)).isTrue();
        assertThat(pointsOfTheHomeTeam()).containsExactly(5);
    }

    @Test
    void confirmVsObjection_confirmFirst_theResultStays() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> confirm(), () -> object());

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(pointsOfTheHomeTeam()).containsExactly(3);
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_CONFIRMED");
    }

    @Test
    void confirmVsObjection_objectionFirst_nothingIsConfirmed() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> object(), () -> confirm());

        assertThat(outcome).containsExactly("DisputeGameResultResponse", "RefusedError");
        assertThat(confirmedAt()).isNull();
        assertThat(scoreRows()).isZero();
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_OBJECTED");
    }

    @Test
    void reopenVsConfirm_reopenFirst_nothingIsConfirmed() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> reopen(), () -> confirm());

        assertThat(outcome).containsExactly("ReopenGameResultResponse", "RefusedError");
        assertThat(resultRows()).isZero();
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_REOPENED");
    }

    @Test
    void reopenVsConfirm_confirmFirst_theConfirmedResultIsReopened() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> confirm(), () -> reopen());

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "ReopenGameResultResponse");
        assertThat(resultRows()).isZero();
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_CONFIRMED", "RESULT_REOPENED");
    }

    @Test
    void takingBackVsConfirm_takenBackFirst_nothingIsConfirmed() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> takeBack(), () -> confirm());

        assertThat(outcome).containsExactly("WithdrawGameResultResponse", "RefusedError");
        assertThat(resultRows()).isZero();
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_TAKEN_BACK");
    }

    @Test
    void takingBackVsConfirm_confirmFirst_theResultStays() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> confirm(), () -> takeBack());

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(pointsOfTheHomeTeam()).containsExactly(3);
    }

    @Test
    void reopeningVsCorrecting_theLastOfTheTwoStands() throws Exception {
        reportThatWaits();
        assertThat(confirm()).isEqualTo("ConfirmGameResultResponse");

        List<String> outcome = race(() -> reopen(), () -> report(owner, 5, 1));

        assertThat(outcome).containsExactly("ReopenGameResultResponse", "ReportGameResultResponse");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(pointsOfTheHomeTeam()).containsExactly(5);
    }

    @Test
    void forfeitVsReport_forfeitFirst_noScoreIsKept() throws Exception {
        List<String> outcome = race(() -> forfeit(), () -> report(homeCaptain));

        assertThat(outcome).containsExactly("ForfeitGameResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("FORFEITED");
        assertThat(scoreRows()).isZero();
    }

    @Test
    void twoScoresAtOnce_onlyTheTenthOfTheDayIsTaken() throws Exception {
        for (int home = 1; home <= 9; home++) {
            assertThat(report(homeCaptain, home, 0)).isEqualTo("ReportGameResultResponse");
        }

        List<String> outcome = race(() -> report(homeCaptain, 10, 0), () -> report(homeCaptain, 11, 0));

        assertThat(outcome).containsExactly("ReportGameResultResponse", "RateLimitedError");
        assertThat(pointsOfTheHomeTeam()).containsExactly(10);
    }

    @Test
    void confirmedTwiceAtOnce_countsOnce() throws Exception {
        reportThatWaits();

        List<String> outcome = race(
                () -> confirm(),
                () -> MemberTestFixtures.answer(
                        owner, LeagueTestFixtures.confirm(gameId, homeSideId, 3, awaySideId, 1)));

        assertThat(outcome).containsOnly("ConfirmGameResultResponse");
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_CONFIRMED");
    }

    @Test
    void takenBackTwiceAtOnce_isTakenBackOnce() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> takeBack(), () -> takeBack());

        assertThat(outcome).containsOnly("WithdrawGameResultResponse");
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_TAKEN_BACK");
    }

    @Test
    void reopenedTwiceAtOnce_isReopenedOnce() throws Exception {
        reportThatWaits();

        List<String> outcome =
                race(() -> reopen(), () -> MemberTestFixtures.answer(owner, LeagueTestFixtures.reopen(gameId)));

        assertThat(outcome).containsOnly("ReopenGameResultResponse");
        assertThat(changes()).containsExactly("RESULT_SENT", "RESULT_REOPENED");
    }

    @Test
    void forfeitedTwiceAtOnce_isForfeitedOnce() throws Exception {
        List<String> outcome = race(() -> forfeit(), () -> forfeit());

        assertThat(outcome).containsOnly("ForfeitGameResponse");
        assertThat(changes()).containsExactly("GAME_FORFEITED");
    }

    private String takeBack() {
        return MemberTestFixtures.answer(homeCaptain, LeagueTestFixtures.withdraw(gameId));
    }

    private String forfeit() {
        return MemberTestFixtures.answer(owner, LeagueTestFixtures.forfeit(gameId, awaySideId));
    }

    @Test
    void updateGameVsConfirm_statusNotReverted() throws Exception {
        reportThatWaits();

        List<String> outcome = race(
                () -> confirm(),
                () -> typename(owner, "updateGame", "id: %s, description: \"moved indoors\"".formatted(gameId)));

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "UpdateGameResponse");
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select game_status, description from game where id = ?", Long.valueOf(gameId));
        assertThat(row).containsEntry("game_status", "FINALIZED").containsEntry("description", "moved indoors");
        assertThat(confirmedAt()).isNotNull();
    }

    @Test
    void moveThenCancel_statusNotReverted() throws Exception {
        List<String> outcome = race(() -> move(), () -> cancel());

        assertThat(outcome).containsExactly("UpdateGameResponse", "CancelGameResponse");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(startDate()).isEqualTo(NEW_START);
    }

    @Test
    void cancelThenMove_moveRefused_statusAndStartUnchanged() throws Exception {
        Instant originalStart = startDate();

        List<String> outcome = race(() -> cancel(), () -> move());

        assertThat(outcome).containsExactly("CancelGameResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(startDate()).isEqualTo(originalStart);
    }

    @Test
    void deleteGame_waitsOnGameLockBeforeDeletingChildren() throws Exception {
        Long id = Long.valueOf(gameId);
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, id)) {
            gate.hold();
            Future<String> delete = pool.submit(() -> typename(owner, "deleteGame", "id: %s".formatted(gameId)));
            gate.awaitWaiters(1);

            assertThat(rosters.teamsNobodyIsDeleting(id))
                    .containsExactlyInAnyOrder(Long.valueOf(homeSideId), Long.valueOf(awaySideId));

            gate.release();
            assertThat(delete.get(10, TimeUnit.SECONDS)).isEqualTo("DeleteGameResponse");
        }
        assertThat(jdbcTemplate.queryForObject("select count(*) from game where id = ?", Long.class, id))
                .isZero();
        assertThat(rosters.sidesOf(id)).isEmpty();
    }

    @Test
    void anotherScoreThenConfirm_doesNotConfirmAScoreNobodySaw() throws Exception {
        reportThatWaits();

        List<String> outcome = race(() -> report(homeCaptain, 5, 1), () -> confirm());

        assertThat(outcome).containsExactly("ReportGameResultResponse", "RefusedError");
        assertThat(gameStatus()).isEqualTo("COMPLETE");
        assertThat(confirmedAt()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUBLIC", "PRIVATE"})
    void aReportWithoutRights_isRefused_withoutWaitingForTheGame(String visibility) throws Exception {
        HttpGraphQlTester stranger = provisionedTester("glc-stranger");
        jdbcTemplate.update("update game set visibility = ? where id = ?", visibility, Long.valueOf(gameId));

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            gate.hold();

            assertThat(withoutWaiting(pool.submit(() -> report(stranger)), "the report"))
                    .isEqualTo("RefusedError");
        }
        assertThat(resultRows()).isZero();
        assertThat(scoreRows()).isZero();
    }

    @ParameterizedTest
    @EnumSource
    void aReporterWhoLosesTheRoleWhileWaiting_isRefused(LeagueStanding standing) throws Exception {
        assertThat(typename(owner, "startGame", "id: %s".formatted(gameId))).isEqualTo("StartGameResponse");
        assertThat(savePoints(owner, gameId, homeSideId, 3, awaySideId, 0)).isEqualTo("SaveGameScoreResponse");
        HttpGraphQlTester caller = provisionedTester("glc-caller");
        Long callerId = getCurrentUserId(caller);
        switch (standing) {
            case ORGANIZATION_ADMIN -> fixtures.addOrgAdmin(orgId, caller, callerId);
            case LEAGUE_ADMIN -> {
                fixtures.addMember(leagueId, caller, callerId);
                fixtures.changeRole(leagueId, callerId, "ADMIN");
            }
        }
        long before = gameRevision(owner, gameId);

        String takeTheRole =
                switch (standing) {
                    case ORGANIZATION_ADMIN -> MemberTestFixtures.remove(fixtures.orgAdminId(orgId, callerId));
                    case LEAGUE_ADMIN -> MemberTestFixtures.changeRole(fixtures.memberId(leagueId, callerId), "MEMBER");
                };
        Callable<String> refused = () -> report(caller);
        Callable<String> lose = () -> MemberTestFixtures.answer(owner, takeTheRole);

        List<String> answers;
        if (standing == LeagueStanding.ORGANIZATION_ADMIN) {
            try (GameRowLockGate gate =
                    new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
                answers = gate.runSecondWhileFirstWaits(refused, lose).reversed();
            }
        } else {
            try (GameRowLockGate gate =
                    GameRowLockGate.holdingCommunity(transactionManager, jdbcTemplate, Long.valueOf(leagueId))) {
                answers = gate.runInQueueOrder(lose, refused);
            }
        }

        assertThat(answers.getFirst()).endsWith("Response");
        assertThat(answers.getLast()).isEqualTo("RefusedError");
        assertThat(resultRows()).isZero();
        assertThat(gameRevision(owner, gameId)).isEqualTo(before);
        assertThat(rosters.pointsOfTeams(Long.valueOf(homeSideId))).containsExactly(3);
    }

    private enum LeagueStanding {
        ORGANIZATION_ADMIN,
        LEAGUE_ADMIN
    }

    private List<String> race(TypenameCall first, TypenameCall second) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            gate.hold();
            Future<String> firstResult = pool.submit(first::call);
            // Postgres queues row-lock waiters first come first served, so waiting for the first writer to
            // block fixes the order in which they run.
            gate.awaitWaiters(1);
            Future<String> secondResult = pool.submit(second::call);
            gate.awaitWaiters(2);
            gate.release();
            return List.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS));
        }
    }

    @FunctionalInterface
    private interface TypenameCall {
        String call();
    }

    private void reportThatWaits() {
        assertThat(report(homeCaptain, 3, 1)).isEqualTo("ReportGameResultResponse");
    }

    private String report(HttpGraphQlTester reporter) {
        return report(reporter, 5, 1);
    }

    private String report(HttpGraphQlTester reporter, int home, int away) {
        return MemberTestFixtures.answer(
                reporter, LeagueTestFixtures.report(gameId, homeSideId, home, awaySideId, away));
    }

    private String confirm() {
        return MemberTestFixtures.answer(awayCaptain, LeagueTestFixtures.confirm(gameId, homeSideId, 3, awaySideId, 1));
    }

    private String object() {
        return MemberTestFixtures.answer(awayCaptain, LeagueTestFixtures.dispute(gameId));
    }

    private String reopen() {
        return MemberTestFixtures.answer(coAdmin, LeagueTestFixtures.reopen(gameId));
    }

    private boolean waitsFor(String sideId) {
        return jdbcTemplate.queryForObject(
                "select reported_side_id = ? and objected_at is not null and confirmed_at is null"
                        + " from game_result where id = ?",
                Boolean.class,
                Long.valueOf(sideId),
                Long.valueOf(gameId));
    }

    private List<Integer> pointsOfTheHomeTeam() {
        return rosters.pointsOfTeams(Long.valueOf(homeSideId));
    }

    private List<String> changes() {
        return jdbcTemplate.queryForList(
                "select action from game_change where game_id = ? order by id", String.class, Long.valueOf(gameId));
    }

    private String move() {
        return typename(
                coAdmin,
                "updateGame",
                "id: \"%s\", localStart: \"%s\"".formatted(gameId, LeagueTestFixtures.newYorkClockTime(NEW_START)));
    }

    private String cancel() {
        return typename(owner, "cancelGame", "gameId: \"%s\"".formatted(gameId));
    }

    private String typename(HttpGraphQlTester tester, String mutation, String inputFields) {
        return tester.document("""
                        mutation { %s(input: { %s }) { __typename } }
                        """.formatted(mutation, inputFields))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .get();
    }

    private String gameStatus() {
        return jdbcTemplate.queryForObject(
                "select game_status from game where id = ?", String.class, Long.valueOf(gameId));
    }

    private Instant startDate() {
        return jdbcTemplate
                .queryForObject("select start_date from game where id = ?", Timestamp.class, Long.valueOf(gameId))
                .toInstant();
    }

    private Timestamp confirmedAt() {
        return jdbcTemplate.queryForObject(
                "select confirmed_at from game_result where id = ?", Timestamp.class, Long.valueOf(gameId));
    }

    private Long resultRows() {
        return jdbcTemplate.queryForObject(
                "select count(*) from game_result where id = ?", Long.class, Long.valueOf(gameId));
    }

    private int scoreRows() {
        return rosters.pointsOfTeams(Long.valueOf(homeSideId), Long.valueOf(awaySideId))
                .size();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
