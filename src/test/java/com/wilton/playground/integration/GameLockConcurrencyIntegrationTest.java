package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * N1 locking: every Game-row lifecycle writer takes the game row lock first, so two writers racing on one
 * league game serialise and neither commits a stale full-row view of the other's state. Each test holds the
 * row lock from a background transaction, and the gate queues {@code first} behind it before {@code second} is
 * submitted, so Postgres grants the row in that order once the holder releases. Each order is a separate test
 * and its outcome is asserted exactly.
 */
class GameLockConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_START = "2030-01-01T18:00:00Z";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester coAdmin;
    private HttpGraphQlTester awayCaptain;
    private LeagueTestFixtures fixtures;

    private String leagueId;
    private String seasonId;
    private String redsId;
    private String bluesId;
    private String gameId;
    private String homeTi;
    private String awayTi;

    @BeforeEach
    void setUp() {
        owner = provisionedTester("glc-owner");
        coAdmin = provisionedTester("glc-co-admin");
        awayCaptain = provisionedTester("glc-away-captain");
        Long coAdminId = getCurrentUserId(coAdmin);
        Long awayId = getCurrentUserId(awayCaptain);
        fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("Lock Org");
        leagueId = fixtures.createLeague(orgId, "Lock League", "PUBLIC");
        fixtures.addMember(leagueId, coAdmin, coAdminId);
        fixtures.promoteToAdmin(leagueId, coAdminId);
        seasonId = fixtures.createSeason(leagueId);
        redsId = fixtures.createTeam(seasonId, "Reds");
        bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayId), awayId);
        gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        homeTi = fixtures.teamInstanceId(gameId, "Reds");
        awayTi = fixtures.teamInstanceId(gameId, "Blues");
    }

    /**
     * A reported, unconfirmed 3-1 result on a SCHEDULED game: the away captain's confirm races the owner's
     * cancel. Exactly one terminal state results, and the loser sees the winner's committed state: a confirm
     * that wins leaves FINALIZED with {@code confirmed_at} set and the cancel rejected; a cancel that wins
     * leaves CANCELLED with the report still unconfirmed and the confirm rejected. A confirm that skipped the
     * lock would read SCHEDULED, then write FINALIZED over the committed CANCELLED.
     */
    @Test
    void confirmVsCancel_cancelFirst_noLostUpdate() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        List<String> outcome = race(() -> cancel(), () -> confirm());

        assertThat(outcome).containsExactly("CancelGameResponse", "GameNotReportableError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(confirmedAt()).isNull();
    }

    @Test
    void confirmVsCancel_confirmFirst_exactlyOneTerminalState() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        List<String> outcome = race(() -> confirm(), () -> cancel());

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "InvalidGameStatusTransitionError");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(confirmedAt()).isNotNull();
    }

    /**
     * The owner cancels while a report queues behind it, cancel first in the lock queue. The
     * report must see the committed CANCELLED game and be rejected, leaving no game_result row. A report that
     * skipped the game lock would read SCHEDULED and insert an unconfirmed row on the cancelled game.
     */
    @Test
    void reportVsCancel_noResultRowOnCancelledGame() throws Exception {
        List<String> outcome = race(() -> cancel(), () -> report());

        assertThat(outcome).containsExactly("CancelGameResponse", "GameNotReportableError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(resultRows()).isZero();
    }

    /**
     * A confirmed result: a league admin voids while the owner unfinalizes. Both take game then game_result,
     * so there is no deadlock, and exactly one of them acts. A void that wins deletes the row and leaves
     * COMPLETE, so the unfinalize finds nothing to undo; an unfinalize that wins clears {@code confirmed_at},
     * so the void finds an unconfirmed report.
     */
    @Test
    void voidThenUnfinalize_noDeadlock_rowGone_onlyVoidAudited() throws Exception {
        reportAndConfirm();

        List<String> outcome = race(() -> voidResult(), () -> unfinalize());

        assertThat(outcome).containsExactly("VoidGameResultResponse", "InvalidGameStatusTransitionError");
        assertThat(gameStatus()).isEqualTo("COMPLETE");
        assertThat(resultRows()).isZero();
        assertThat(auditActions()).containsExactly("VOID");
    }

    @Test
    void unfinalizeThenVoid_noDeadlock_rowUnconfirmed_onlyUnfinalizeAudited() throws Exception {
        reportAndConfirm();

        List<String> outcome = race(() -> unfinalize(), () -> voidResult());

        assertThat(outcome).containsExactly("UnfinalizeGameResultsResponse", "GameResultNotConfirmedError");
        assertThat(gameStatus()).isEqualTo("COMPLETE");
        assertThat(resultRows()).isOne();
        assertThat(confirmedAt()).isNull();
        assertThat(auditActions()).containsExactly("UNFINALIZE");
    }

    /**
     * A SCHEDULED game with an unconfirmed 3-1 report: the owner edits the description while the away
     * captain confirms. Both succeed, and the update must not write its stale SCHEDULED status back over the
     * FINALIZED the confirm committed (backend review #3).
     */
    @Test
    void updateGameVsConfirm_statusNotReverted() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        // Confirm commits first, so the update must read FINALIZED rather than write back its own view.
        List<String> outcome = race(
                () -> confirm(),
                () -> typename(owner, "updateGame", "id: %s, description: \"moved indoors\"".formatted(gameId)));

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "UpdateGameResponse");
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select game_status, description from game where id = ?", Long.valueOf(gameId));
        assertThat(row).containsEntry("game_status", "FINALIZED").containsEntry("description", "moved indoors");
        assertThat(confirmedAt()).isNotNull();
    }

    /**
     * A SCHEDULED game: a league admin reschedules while the owner cancels, reschedule first in the lock
     * queue. The reschedule moves the start date, then the cancel lands, so the game ends CANCELLED with the
     * new date and never goes back to SCHEDULED.
     */
    @Test
    void rescheduleThenCancel_statusNotReverted() throws Exception {
        List<String> outcome = race(() -> reschedule(), () -> cancel());

        assertThat(outcome).containsExactly("RescheduleGameResponse", "CancelGameResponse");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(startDate()).isEqualTo(Instant.parse(NEW_START));
    }

    /**
     * The same race with cancel first in the lock queue: the reschedule must see the committed CANCELLED
     * game, reject, and leave the start date alone instead of writing its stale SCHEDULED view back.
     */
    @Test
    void cancelThenReschedule_rescheduleRejected_statusNotReverted() throws Exception {
        Instant originalStart = startDate();

        List<String> outcome = race(() -> cancel(), () -> reschedule());

        assertThat(outcome).containsExactly("CancelGameResponse", "InvalidGameStatusTransitionError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(startDate()).isEqualTo(originalStart);
    }

    /**
     * A reported 3-1 result: the owner's score edit queues behind the away captain's confirm. The edit must
     * see the committed FINALIZED game and write exactly one SCORE_EDIT audit row. An edit that skipped the
     * game lock would read SCHEDULED, skip the audit, and never block on the row.
     */
    @Test
    void confirmThenScoreEdit_editSeesFinalized_audited() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        List<String> outcome = race(() -> confirm(), () -> setScore(owner, homeTi, 0));

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "UpdateGameParticipantResponse");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(auditActions()).containsExactly("SCORE_EDIT");
    }

    /**
     * The same race through the batch {@code updateGameParticipants} the web client's scoreboard sends: both
     * team instances of one game in one call. The batch must lock the game before it reads the status, see the
     * committed FINALIZED game, and write exactly one SCORE_EDIT audit row for the whole batch.
     */
    @Test
    void confirmThenBatchScoreEdit_editSeesFinalized_audited() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);
        String scoreboardSave = ("teamInstances: { teamInstances: ["
                        + " { id: %s, metadata: { basketball: { score: 0 } } },"
                        + " { id: %s, metadata: { basketball: { score: 1 } } } ] }")
                .formatted(homeTi, awayTi);

        List<String> outcome = race(() -> confirm(), () -> typename(owner, "updateGameParticipants", scoreboardSave));

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "UpdateGameParticipantsResponse");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(auditActions()).containsExactly("SCORE_EDIT");
    }

    /**
     * Another transaction holds the game row lock while the owner deletes the game. deleteGame must wait on
     * the game row before its JPA cascade deletes the team instances (and their metadata) ahead of the game
     * row. A delete that removed the children first and then waited on the game would hold team_instance row
     * locks that a score edit holding the game lock needs next (metadata UPDATE, audit INSERT's
     * {@code FOR KEY SHARE} on the winner), which is a deadlock (40P01).
     */
    @Test
    void deleteGame_waitsOnGameLockBeforeDeletingChildren() throws Exception {
        Long id = Long.valueOf(gameId);
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, id)) {
            gate.hold();
            Future<String> delete = pool.submit(() -> typename(owner, "deleteGame", "id: %s".formatted(gameId)));
            gate.awaitWaiters(1);

            // NOWAIT fails at once if the queued delete already holds a lock on a team_instance row.
            assertThat(jdbcTemplate.queryForList(
                            "select id from team_instance where game_id = ? for key share nowait", Long.class, id))
                    .containsExactlyInAnyOrder(Long.valueOf(homeTi), Long.valueOf(awayTi));

            gate.release();
            assertThat(delete.get(10, TimeUnit.SECONDS)).isEqualTo("DeleteGameResponse");
        }
        assertThat(jdbcTemplate.queryForObject("select count(*) from game where id = ?", Long.class, id))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from team_instance where game_id = ?", Long.class, id))
                .isZero();
    }

    /**
     * A reported 3-1 result: a score edit that ties the game queues before the confirm and commits first. The
     * confirm must see the tie and reject it, leaving the game unconfirmed. An unlocked edit could tie the
     * scores after the confirm's check, leaving a FINALIZED game with tied scores.
     */
    @Test
    void scoreEditToTieThenConfirm_confirmRejectsTie() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        List<String> outcome = race(() -> setScore(owner, homeTi, 1), () -> confirm());

        assertThat(outcome).containsExactly("UpdateGameParticipantResponse", "ScoreNotEnteredError");
        assertThat(gameStatus()).isEqualTo("SCHEDULED");
        assertThat(confirmedAt()).isNull();
    }

    /**
     * The gate holds the lower-id game g1. Batch B = [g1 team, g2 team] queues first and batch A = [g2 team,
     * g1 team] second. Locking in request order would let A take g2 and wait on g1, and after the release B
     * would hold g1 and wait on g2: a deadlock (40P01). Locking in id order makes both wait on g1 first.
     */
    @Test
    void batchScoreEdits_oppositeGameOrder_noDeadlock() throws Exception {
        String gameId2 = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        // race() gates gameId, so it must be the lower id that both batches lock first.
        assertThat(Long.valueOf(gameId)).isLessThan(Long.valueOf(gameId2));
        String homeTi2 = fixtures.teamInstanceId(gameId2, "Reds");

        List<String> outcome = race(
                () -> typename(owner, "updateGameParticipants", batchScores(homeTi, homeTi2)),
                () -> typename(owner, "updateGameParticipants", batchScores(homeTi2, homeTi)));

        assertThat(outcome).containsExactly("UpdateGameParticipantsResponse", "UpdateGameParticipantsResponse");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Holds the game row lock, starts the writers one after the other, waits until the database shows both
     * blocked behind the holder, releases, and returns their result {@code __typename}s in argument order.
     * {@code first} acquires the row lock before {@code second}.
     */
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

    private void reportAndConfirm() {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);
        assertThat(confirm()).isEqualTo("ConfirmGameResultResponse");
    }

    private String report() {
        return typename(owner, "reportGameResult", "gameId: \"%s\"".formatted(gameId));
    }

    private String confirm() {
        return typename(awayCaptain, "confirmGameResult", "gameId: \"%s\"".formatted(gameId));
    }

    private String voidResult() {
        return typename(coAdmin, "voidGameResult", "gameId: \"%s\", reason: \"scorer mistake\"".formatted(gameId));
    }

    private String unfinalize() {
        return typename(owner, "unfinalizeGameResults", "id: %s".formatted(gameId));
    }

    private List<String> auditActions() {
        return jdbcTemplate.queryForList(
                "select action from game_result_audit where game_id = ?", String.class, Long.valueOf(gameId));
    }

    private String reschedule() {
        return typename(coAdmin, "rescheduleGame", "gameId: \"%s\", newStartDate: \"%s\"".formatted(gameId, NEW_START));
    }

    private String cancel() {
        return typename(owner, "cancelGame", "gameId: \"%s\"".formatted(gameId));
    }

    private String setScore(HttpGraphQlTester tester, String teamInstanceId, int score) {
        return typename(
                tester,
                "updateGameParticipant",
                "teamInstance: { id: %s, metadata: { basketball: { score: %d } } }".formatted(teamInstanceId, score));
    }

    /** Sets both team instances' scores to 2 in one {@code updateGameParticipants} batch, in argument order. */
    private static String batchScores(String firstTeamInstanceId, String secondTeamInstanceId) {
        return ("teamInstances: { teamInstances: ["
                        + " { id: %s, metadata: { basketball: { score: 2 } } },"
                        + " { id: %s, metadata: { basketball: { score: 2 } } } ] }")
                .formatted(firstTeamInstanceId, secondTeamInstanceId);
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

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
