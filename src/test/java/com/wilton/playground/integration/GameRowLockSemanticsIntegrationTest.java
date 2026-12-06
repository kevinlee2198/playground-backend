package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.repository.GameRepository;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GameRowLockSemanticsIntegrationTest extends AbstractIntegrationTest {

    private static final String SINGLE_GAME_LOCK = "id=$1 for no key update";
    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private HttpGraphQlTester owner;
    private Long gameId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        owner = authenticatedTester("grls-owner");
        provisionUser(owner);
        gameId = Long.valueOf(createTennisSinglesGameAndGetId(owner));
    }

    @Test
    void pooledConnections_haveTenSecondLockTimeout() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertThat(jdbc.queryForObject("show lock_timeout", String.class)).isEqualTo("10s");
        }
    }

    /** FOR NO KEY UPDATE is compatible with the FOR KEY SHARE a child INSERT's FK check takes; FOR UPDATE is not. */
    @Test
    void gameLock_allowsConcurrentChildRowInserts() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            tx.executeWithoutResult(s -> {
                jdbc.execute("set local lock_timeout = '500ms'");
                jdbc.update("insert into game_reminder_sent (game_id) values (?)", gameId);
            });

            assertThat(jdbc.queryForObject(
                            "select count(*) from game_reminder_sent where game_id = ?", Long.class, gameId))
                    .isOne();
        }
    }

    /**
     * Asserts SQLSTATE 55P03 (lock_not_available) rather than an exception type: raw {@link JdbcTemplate} uses
     * Spring's {@code SQLExceptionSubclassTranslator}, which leaves 55P03 uncategorized. Application code
     * reaches the database through Hibernate, which maps it to {@link PessimisticLockingFailureException}
     * (see {@link #gameLockWaiter_failsWithPessimisticLockingFailure}).
     */
    @Test
    void gameLock_stillExcludesOtherWriters() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.queryForObject(
                            "select id from game where id = ? for no key update nowait", Long.class, gameId)))
                    .cause()
                    .isInstanceOfSatisfying(
                            SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("55P03"));
        }
    }

    @Test
    void gameLockWaiter_failsWithPessimisticLockingFailure() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                        jdbc.execute("set local lock_timeout = '200ms'");
                        gameRepository.findWithLockById(gameId);
                    }))
                    .isInstanceOf(PessimisticLockingFailureException.class);
        }
    }

    @Test
    void singlesScoreUpdate_onAStandaloneGame_waitsOnTheGameLock() throws Exception {
        Long participantId = addOwnerAsPlayer(gameId);

        String answer;
        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = holdingTheGame(gameId)) {
            gate.hold();
            Future<String> update = pool.submit(() -> updateSinglesScore(participantId));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();
            answer = update.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(answer).isEqualTo("UpdateGameParticipantResponse");
    }

    @Test
    void singlesScoreUpdate_onAGroupGame_doesNotWaitOnTheGameLock() throws Exception {
        Long groupGameId = groupSinglesGameWithTheOwnerPlaying();
        Long participantId = jdbc.queryForObject(
                "select id from individual_participant where game_id = ? and user_id = ?",
                Long.class,
                groupGameId,
                getCurrentUserId(owner));

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = holdingTheGame(groupGameId)) {
            gate.hold();

            String answer =
                    withoutWaiting(pool.submit(() -> updateSinglesScore(participantId)), "the group game's update");

            assertThat(answer).isEqualTo("UpdateGameParticipantResponse");
        }
    }

    private GameRowLockGate holdingTheGame(Long lockedGameId) {
        return GameRowLockGate.holdingThenRollingBack(
                transactionManager,
                jdbc,
                "Game " + lockedGameId,
                () -> gameRepository.findWithLockById(lockedGameId).orElseThrow());
    }

    private Long addOwnerAsPlayer(Long singlesGameId) {
        Long ownerId = getCurrentUserId(owner);
        owner.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) { __typename }
                        }
                        """.formatted(singlesGameId, ownerId))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
        return jdbc.queryForObject(
                "select id from individual_participant where game_id = ? and user_id = ?",
                Long.class,
                singlesGameId,
                ownerId);
    }

    private Long groupSinglesGameWithTheOwnerPlaying() {
        GroupTestFixtures groups = new GroupTestFixtures(owner);
        String groupId = groups.createGroup("Lock Group");
        Long seriesId = Long.parseLong(groups.createSinglesSeries(groupId));
        LocalDate occurrence = jdbc.queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, seriesId)
                .toInstant()
                .atZone(GROUP_ZONE)
                .toLocalDate();
        owner.document("""
                        mutation {
                          upsertOccurrenceRsvp(input: { seriesId: "%d", occurrenceDate: "%s", answer: YES }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, occurrence))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertOccurrenceRsvpResponse");
        owner.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: "%d", occurrenceDate: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, occurrence))
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("CreateGameFromSeriesOccurrenceResponse");
        return jdbc.queryForObject(
                "select id from game where source_series_id = ? and source_occurrence_date = ?",
                Long.class,
                seriesId,
                occurrence);
    }

    private String updateSinglesScore(Long participantId) {
        return owner.document("""
                        mutation {
                          updateGameParticipant(input: { individual: {
                            id: %s
                            metadata: { tennis: { setsWon: 1, sets: [{ gamesWon: 6 }] } }
                          } }) { __typename }
                        }
                        """.formatted(participantId))
                .execute()
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .get();
    }
}
