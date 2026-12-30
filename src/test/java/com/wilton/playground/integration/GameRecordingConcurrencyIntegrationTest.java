package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GAME_INSERT;
import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.security.ShareTokens;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class GameRecordingConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String HOLDER = "Logged game holder";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentDuplicate_secondCallWaits_thenReturnsTheFirstGame() throws Exception {
        HttpGraphQlTester tester = authenticatedTester("rec-race-duplicate");
        Long callerId = getCurrentUserId(tester);
        UUID requestId = UUID.randomUUID();
        AtomicReference<Long> holderGame = new AtomicReference<>();

        String answered = ArchiveRaceSupport.waiterBehind(
                transactionManager,
                jdbcTemplate,
                HOLDER,
                () -> {
                    Long gameId = insertLoggedGame(callerId, requestId);
                    jdbcTemplate.update(
                            "INSERT INTO game_member (game_id, user_id, role) VALUES (?, ?, 'OWNER')",
                            gameId,
                            callerId);
                    jdbcTemplate.update(
                            "INSERT INTO tennis_game_metadata (game_id, format) VALUES (?, 'SINGLES')", gameId);
                    holderGame.set(gameId);
                },
                GAME_INSERT,
                () -> logGame(tester, callerId, requestId));

        assertThat(answered).isEqualTo(holderGame.get().toString());
        assertThat(gameIds(callerId, requestId)).containsExactly(holderGame.get());
    }

    @Test
    void concurrentDuplicate_holderRollsBack_secondCallSavesItsOwnGame() throws Exception {
        HttpGraphQlTester tester = authenticatedTester("rec-race-rollback");
        Long callerId = getCurrentUserId(tester);
        UUID requestId = UUID.randomUUID();
        AtomicReference<Long> holderGame = new AtomicReference<>();

        String answered;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holdingThenRollingBack(
                        transactionManager,
                        jdbcTemplate,
                        HOLDER,
                        () -> holderGame.set(insertLoggedGame(callerId, requestId)))) {
            gate.hold();
            Future<String> answer = pool.submit(() -> logGame(tester, callerId, requestId));
            gate.awaitWaiterOn(GAME_INSERT);
            gate.release();
            answered = answer.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(answered).isNotEqualTo(holderGame.get().toString());
        assertThat(gameIds(callerId, requestId)).containsExactly(Long.valueOf(answered));
    }

    private Long insertLoggedGame(Long recorderId, UUID requestId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, visibility, stat_entry_mode, origin,"
                        + " result_recorded_at, result_recorded_by_id, record_request_id,"
                        + " share_token, time_zone)"
                        + " VALUES ('TENNIS', 'COMPLETE', now() - interval '1 day', 'PRIVATE', 'SELF_REPORT', 'LOGGED',"
                        + " now(), ?, ?, ?, 'UTC') RETURNING id",
                Long.class,
                recorderId,
                requestId,
                ShareTokens.newToken());
    }

    private List<Long> gameIds(Long recorderId, UUID requestId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM game WHERE result_recorded_by_id = ? AND record_request_id = ?",
                Long.class,
                recorderId,
                requestId);
    }

    private static String logGame(HttpGraphQlTester tester, Long callerId, UUID requestId) {
        return tester.document(
                        """
                        mutation {
                          logGame(input: {
                            requestId: "%s"
                            sport: { tennis: { format: SINGLES } }
                            start: { date: "%s", timeZone: "UTC" }
                            sides: [{ athletes: [{ userId: "%s" }] }, { athletes: [{ newGuestName: "Dave" }] }]
                            visibility: PRIVATE
                          }) {
                            ... on LogGameResponse { game { id } }
                          }
                        }
                        """.formatted(requestId, LocalDate.now(ZoneOffset.UTC).minusDays(1), callerId))
                .execute()
                .path("logGame.game.id")
                .entity(String.class)
                .get();
    }
}
