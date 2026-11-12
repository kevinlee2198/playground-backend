package com.wilton.playground.integration;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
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
 * Holds the pessimistic row lock on one row (a {@code game} row by default, or a {@code resource_metadata} row via
 * {@link #forResourceMetadata}), or an owner's slot lock via {@link #forOwnerSlot}, from a background transaction,
 * so a test can queue concurrent writers behind it, wait until they are all blocked on the lock, and then let them
 * run. Makes lock-ordering races deterministic without sleeps.
 */
final class GameRowLockGate implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    /**
     * Counts the sessions in the transitive blocking chain behind the holder. A second queued writer is
     * blocked by the first writer's tuple lock, not by the holder, so direct blockers alone undercount.
     */
    private static final String BLOCKED_BEHIND_HOLDER_SQL = "with recursive chain(pid) as ("
            + " select ? union"
            + " select a.pid from pg_stat_activity a join chain c on c.pid = any(pg_blocking_pids(a.pid)))"
            + " select count(*) - 1 from chain";

    private final TransactionTemplate transactionTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final Runnable lockStep;
    private final String label;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final CountDownLatch locked = new CountDownLatch(1);
    private final CountDownLatch released = new CountDownLatch(1);
    private Future<?> holder;
    private volatile Integer holderPid;

    /** Gate on the {@code game} row, locked the way the service locks it. */
    GameRowLockGate(
            PlatformTransactionManager transactionManager,
            GameRepository gameRepository,
            JdbcTemplate jdbcTemplate,
            Long gameId) {
        this(
                transactionManager,
                jdbcTemplate,
                () -> gameRepository.findWithLockById(gameId).orElseThrow(),
                "Game " + gameId);
    }

    private GameRowLockGate(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Runnable lockStep, String label) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.jdbcTemplate = jdbcTemplate;
        this.lockStep = lockStep;
        this.label = label;
    }

    /** Gate on one {@code resource_metadata} row, locked with {@code select ... for update}. */
    static GameRowLockGate forResourceMetadata(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Long resourceId) {
        return new GameRowLockGate(
                transactionManager,
                jdbcTemplate,
                () -> jdbcTemplate.queryForObject(
                        "select id from resource_metadata where id = ? for update", Long.class, resourceId),
                "Resource " + resourceId);
    }

    /**
     * Gate on one owner's single-purpose slot: the advisory lock a replacing confirm takes, taken through the same
     * repository method. {@code pg_blocking_pids} reports advisory waiters, so {@link #awaitWaiters} works unchanged.
     */
    static GameRowLockGate forOwnerSlot(
            PlatformTransactionManager transactionManager,
            ResourceMetadataRepository repository,
            JdbcTemplate jdbcTemplate,
            UploadPurpose purpose,
            Long ownerEntityId) {
        String slotKey = purpose.slotKey(ownerEntityId);
        return new GameRowLockGate(
                transactionManager, jdbcTemplate, () -> repository.lockOwnerSlot(slotKey), "Slot " + slotKey);
    }

    /** Takes the row lock on a background thread and returns once it is held. */
    void hold() throws InterruptedException {
        holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            lockStep.run();
            // Same transaction, hence the same backend connection that holds the lock.
            holderPid = jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
            locked.countDown();
            try {
                released.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        if (!locked.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException(label + " row lock was not acquired");
        }
    }

    /** Waits until at least {@code n} database sessions are (transitively) blocked behind the held lock. */
    void awaitWaiters(int n) {
        Awaitility.await()
                .atMost(TIMEOUT)
                .pollInterval(Duration.ofMillis(20))
                .until(() -> jdbcTemplate.queryForObject(BLOCKED_BEHIND_HOLDER_SQL, Long.class, holderPid) >= n);
    }

    /** Commits the holding transaction, letting the queued writers acquire the lock. */
    void release() throws InterruptedException, ExecutionException, TimeoutException {
        released.countDown();
        if (holder != null) {
            holder.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Holds the lock, queues {@code first}, then {@code second}, behind it so each acquires it in that order, then
     * releases and lets them run. Each callable fails on a top-level error. Returns their results in submission
     * order.
     */
    List<String> runInQueueOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> firstResult;
            Future<String> secondResult;
            // Release before the pool closes: closing waits for the queued requests, which wait on the gate.
            try {
                hold();
                firstResult = pool.submit(first);
                awaitWaiters(1);
                secondResult = pool.submit(second);
                awaitWaiters(2);
            } finally {
                release();
            }
            return List.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS));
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
