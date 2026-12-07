package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.GAME_INSERT;
import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.impl.ShareTokens;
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
    void concurrentDuplicate_withANewLocation_secondCallWaits_thenReturnsTheFirstGame() throws Exception {
        HttpGraphQlTester tester = authenticatedTester("rec-race-location");
        Long callerId = getCurrentUserId(tester);
        UUID requestId = UUID.randomUUID();
        String street = "Race " + requestId;
        AtomicReference<Long> holderGame = new AtomicReference<>();

        String answered = ArchiveRaceSupport.waiterBehind(
                transactionManager,
                jdbcTemplate,
                HOLDER,
                () -> {
                    Long gameId = insertLoggedGame(callerId, requestId, insertLocation(street));
                    jdbcTemplate.update(
                            "INSERT INTO game_member (game_id, user_id, role) VALUES (?, ?, 'OWNER')",
                            gameId,
                            callerId);
                    jdbcTemplate.update(
                            "INSERT INTO tennis_game_metadata (game_id, format) VALUES (?, 'SINGLES')", gameId);
                    holderGame.set(gameId);
                },
                GAME_INSERT,
                () -> logGame(tester, callerId, requestId, location(street)));

        assertThat(answered).isEqualTo(holderGame.get().toString());
        assertThat(gameIds(callerId, requestId)).containsExactly(holderGame.get());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM location WHERE street = ?", Long.class, street))
                .isEqualTo(1);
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
                        () -> holderGame.set(insertLoggedGame(callerId, requestId, null)))) {
            gate.hold();
            Future<String> answer = pool.submit(() -> logGame(tester, callerId, requestId, ""));
            gate.awaitWaiterOn(GAME_INSERT);
            gate.release();
            answered = answer.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(answered).isNotEqualTo(holderGame.get().toString());
        assertThat(gameIds(callerId, requestId)).containsExactly(Long.valueOf(answered));
    }

    private Long insertLocation(String street) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO location (name, street, city, state, postal_code, country)"
                        + " VALUES ('Court 3', ?, 'Chicago', 'IL', '60601', 'US') RETURNING id",
                Long.class,
                street);
    }

    private Long insertLoggedGame(Long recorderId, UUID requestId, Long locationId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date, visibility, stat_entry_mode, origin,"
                        + " result_recorded_at, result_recorded_by_id, record_request_id, score_recorded, location_id,"
                        + " share_token)"
                        + " VALUES ('TENNIS', 'COMPLETE', now() - interval '1 day', 'PRIVATE', 'SELF_REPORT', 'LOGGED',"
                        + " now(), ?, ?, false, ?, ?) RETURNING id",
                Long.class,
                recorderId,
                requestId,
                locationId,
                ShareTokens.newToken());
    }

    private List<Long> gameIds(Long recorderId, UUID requestId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM game WHERE result_recorded_by_id = ? AND record_request_id = ?",
                Long.class,
                recorderId,
                requestId);
    }

    private static String location(String street) {
        return """
                location: {
                  name: "Court 3"
                  address: { street: "%s", city: "Chicago", state: "IL", postalCode: "60601", country: "US" }
                }
                """.formatted(street);
    }

    private static String logGame(HttpGraphQlTester tester, Long callerId, UUID requestId, String extra) {
        return tester.document(
                        """
                        mutation {
                          logGame(input: {
                            requestId: "%s"
                            sport: { tennis: { format: SINGLES } }
                            start: { date: "%s", timeZone: "UTC" }
                            sides: [{ players: [{ userId: "%s" }] }, { players: [{ newGuestName: "Dave" }] }]
                            visibility: PRIVATE
                            %s
                          }) {
                            ... on LogGameResponse { game { id } }
                          }
                        }
                        """.formatted(requestId, LocalDate.now(ZoneOffset.UTC).minusDays(1), callerId, extra))
                .execute()
                .path("logGame.game.id")
                .entity(String.class)
                .get();
    }
}
