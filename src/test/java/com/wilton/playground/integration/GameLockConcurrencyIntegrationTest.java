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

    @Test
    void reportVsCancel_noResultRowOnCancelledGame() throws Exception {
        List<String> outcome = race(() -> cancel(), () -> report());

        assertThat(outcome).containsExactly("CancelGameResponse", "GameNotReportableError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(resultRows()).isZero();
    }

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

    @Test
    void updateGameVsConfirm_statusNotReverted() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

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
    void rescheduleThenCancel_statusNotReverted() throws Exception {
        List<String> outcome = race(() -> reschedule(), () -> cancel());

        assertThat(outcome).containsExactly("RescheduleGameResponse", "CancelGameResponse");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(startDate()).isEqualTo(Instant.parse(NEW_START));
    }

    @Test
    void cancelThenReschedule_rescheduleRejected_statusNotReverted() throws Exception {
        Instant originalStart = startDate();

        List<String> outcome = race(() -> cancel(), () -> reschedule());

        assertThat(outcome).containsExactly("CancelGameResponse", "InvalidGameStatusTransitionError");
        assertThat(gameStatus()).isEqualTo("CANCELLED");
        assertThat(startDate()).isEqualTo(originalStart);
    }

    @Test
    void confirmThenScoreEdit_editSeesFinalized_audited() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        List<String> outcome = race(() -> confirm(), () -> setScore(owner, homeTi, 0));

        assertThat(outcome).containsExactly("ConfirmGameResultResponse", "UpdateGameParticipantResponse");
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        assertThat(auditActions()).containsExactly("SCORE_EDIT");
    }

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

    @Test
    void deleteGame_waitsOnGameLockBeforeDeletingChildren() throws Exception {
        Long id = Long.valueOf(gameId);
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, id)) {
            gate.hold();
            Future<String> delete = pool.submit(() -> typename(owner, "deleteGame", "id: %s".formatted(gameId)));
            gate.awaitWaiters(1);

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

    @Test
    void scoreEditToTieThenConfirm_confirmRejectsTie() throws Exception {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        List<String> outcome = race(() -> setScore(owner, homeTi, 1), () -> confirm());

        assertThat(outcome).containsExactly("UpdateGameParticipantResponse", "ScoreNotEnteredError");
        assertThat(gameStatus()).isEqualTo("SCHEDULED");
        assertThat(confirmedAt()).isNull();
    }

    @Test
    void batchScoreEdits_oppositeGameOrder_noDeadlock() throws Exception {
        String gameId2 = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        assertThat(Long.valueOf(gameId)).isLessThan(Long.valueOf(gameId2));
        String homeTi2 = fixtures.teamInstanceId(gameId2, "Reds");

        List<String> outcome = race(
                () -> typename(owner, "updateGameParticipants", batchScores(homeTi, homeTi2)),
                () -> typename(owner, "updateGameParticipants", batchScores(homeTi2, homeTi)));

        assertThat(outcome).containsExactly("UpdateGameParticipantsResponse", "UpdateGameParticipantsResponse");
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
