package com.wilton.playground.integration;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Holds the pessimistic row lock on one row (a {@code game} row by default, or a {@code resource_metadata} row via
 * {@link #forResourceMetadata}), an owner's slot lock via {@link #forOwnerSlot}, or the locks a real service call
 * takes via {@link #holding}, from a background transaction, so a test can queue concurrent writers behind it, wait
 * until they are all blocked on the lock (or on a given statement), and then let them run. Makes lock-ordering
 * races deterministic without sleeps.
 */
final class GameRowLockGate implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    /**
     * Bound for a waiter that is a whole GraphQL and Cerbos request to reach its blocking statement; under the
     * database {@code lock_timeout} of 10 s.
     */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);

    /**
     * Counts the sessions in the transitive blocking chain behind the holder. A second queued writer is
     * blocked by the first writer's tuple lock, not by the holder, so direct blockers alone undercount.
     */
    private static final String BLOCKED_BEHIND_HOLDER_SQL = "with recursive chain(pid) as ("
            + " select ? union"
            + " select a.pid from pg_stat_activity a join chain c on c.pid = any(pg_blocking_pids(a.pid)))"
            + " select count(*) - 1 from chain";

    /** The statements the sessions in that chain are waiting on for a lock, the holder excluded. */
    private static final String LOCK_WAITS_BEHIND_HOLDER_SQL = "with recursive chain(pid) as ("
            + " select ? union"
            + " select a.pid from pg_stat_activity a join chain c on c.pid = any(pg_blocking_pids(a.pid)))"
            + " select a.query from pg_stat_activity a join chain c on c.pid = a.pid"
            + " where a.pid <> ? and a.wait_event_type = 'Lock'";

    /** How long the holder keeps its transaction open at most; past it, the holder rolls back and fails. */
    private static final Duration MAX_HOLD = Duration.ofSeconds(30);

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

    /**
     * Gate on whatever locks {@code step} takes: typically a real service call, whose transaction joins the
     * holder's, so every lock the call takes is held until {@link #release}. Its unflushed writes are flushed
     * at that commit.
     */
    static GameRowLockGate holding(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, String label, Runnable step) {
        return new GameRowLockGate(transactionManager, jdbcTemplate, step, label);
    }

    /**
     * Takes the row lock on a background thread and returns once it is held. Fails fast with the holder's own
     * exception if the lock step fails.
     */
    void hold() throws InterruptedException {
        holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            lockStep.run();
            // Same transaction, hence the same backend connection that holds the lock.
            holderPid = jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
            locked.countDown();
            try {
                if (!released.await(MAX_HOLD.toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException(label + " was held for " + MAX_HOLD + " without release");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (!locked.await(20, TimeUnit.MILLISECONDS)) {
            if (holder.isDone()) {
                try {
                    holder.get();
                } catch (ExecutionException e) {
                    throw new IllegalStateException(label + " lock step failed", e.getCause());
                }
                throw new IllegalStateException(label + " holder finished without taking the lock");
            }
            if (System.nanoTime() - deadline > 0) {
                throw new IllegalStateException(label + " row lock was not acquired");
            }
        }
    }

    /** Waits until at least {@code n} database sessions are (transitively) blocked behind the held lock. */
    void awaitWaiters(int n) {
        Awaitility.await()
                .atMost(TIMEOUT)
                .pollInterval(Duration.ofMillis(20))
                .until(() -> jdbcTemplate.queryForObject(BLOCKED_BEHIND_HOLDER_SQL, Long.class, holderPid) >= n);
    }

    /**
     * Waits until a session (transitively) blocked behind the holder is waiting for a lock on a statement
     * containing {@code sqlFragment}, ignoring case. Proves where a waiter blocks, not only that it does: fails
     * with the statements actually waiting when none matches in time.
     */
    void awaitWaiterOn(String sqlFragment) {
        awaitWaitersOn(sqlFragment, 1);
    }

    /** Like {@link #awaitWaiterOn}, but waits until at least {@code n} sessions are blocked on that statement. */
    void awaitWaitersOn(String sqlFragment, int n) {
        String fragment = sqlFragment.toLowerCase(Locale.ROOT);
        AtomicReference<List<String>> waiting = new AtomicReference<>(List.of());
        try {
            Awaitility.await()
                    .atMost(REQUEST_TIMEOUT)
                    .pollInterval(Duration.ofMillis(20))
                    .until(() -> {
                        waiting.set(jdbcTemplate.queryForList(
                                LOCK_WAITS_BEHIND_HOLDER_SQL, String.class, holderPid, holderPid));
                        return waiting.get().stream()
                                        .filter(query ->
                                                query.toLowerCase(Locale.ROOT).contains(fragment))
                                        .count()
                                >= n;
                    });
        } catch (ConditionTimeoutException e) {
            throw new AssertionError(
                    label + ": fewer than " + n + " waiters blocked on '" + sqlFragment + "'; lock waits behind it: "
                            + waiting.get(),
                    e);
        }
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
