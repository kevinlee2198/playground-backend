package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.repository.GameRepository;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pins the game-row lock contract against real Postgres: {@link GameRepository#findWithLockById} takes
 * {@code FOR NO KEY UPDATE} (other writers excluded, child-row FK checks not blocked), and every pooled
 * connection bounds lock waits with a 10 s {@code lock_timeout}, so a waiter fails with
 * {@link PessimisticLockingFailureException} instead of queueing forever behind a stuck holder.
 */
class GameRowLockSemanticsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private Long gameId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        HttpGraphQlTester owner = authenticatedTester("grls-owner");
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

    /** The translation a timed-out waiter surfaces; the 10s global is pinned by pooledConnections_haveTenSecondLockTimeout. */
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
}
