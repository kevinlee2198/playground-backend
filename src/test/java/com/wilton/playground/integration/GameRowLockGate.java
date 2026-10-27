package com.wilton.playground.integration;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.awaitility.Awaitility;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Holds the pessimistic row lock on one {@code game} row from a background transaction, so a test can
 * queue concurrent writers behind it, wait until they are all blocked on the lock, and then let them
 * run. Makes lock-ordering races deterministic without sleeps.
 */
final class GameRowLockGate implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private static final String LOCK_WAITERS_SQL = "select count(*) from pg_stat_activity"
            + " where datname = current_database() and wait_event_type = 'Lock'";

    private final TransactionTemplate transactionTemplate;
    private final GameRepository gameRepository;
    private final JdbcTemplate jdbcTemplate;
    private final Long gameId;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final CountDownLatch locked = new CountDownLatch(1);
    private final CountDownLatch released = new CountDownLatch(1);
    private Future<?> holder;

    GameRowLockGate(
            PlatformTransactionManager transactionManager,
            GameRepository gameRepository,
            JdbcTemplate jdbcTemplate,
            Long gameId) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.gameRepository = gameRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.gameId = gameId;
    }

    /** Takes the row lock on a background thread and returns once it is held. */
    void hold() throws InterruptedException {
        holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            gameRepository.findWithLockById(gameId).orElseThrow();
            locked.countDown();
            try {
                released.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        if (!locked.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("Game " + gameId + " row lock was not acquired");
        }
    }

    /** Waits until at least {@code n} database sessions are blocked on a lock. */
    void awaitWaiters(int n) {
        Awaitility.await()
                .atMost(TIMEOUT)
                .pollInterval(Duration.ofMillis(20))
                .until(() -> jdbcTemplate.queryForObject(LOCK_WAITERS_SQL, Long.class) >= n);
    }

    /** Commits the holding transaction, letting the queued writers acquire the lock. */
    void release() throws InterruptedException, ExecutionException, TimeoutException {
        released.countDown();
        if (holder != null) {
            holder.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void close() throws InterruptedException, ExecutionException, TimeoutException {
        try {
            release();
        } finally {
            executor.shutdownNow();
        }
    }
}
