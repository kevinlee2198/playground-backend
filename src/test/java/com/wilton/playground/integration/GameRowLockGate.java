package com.wilton.playground.integration;

import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.resource.domain.UploadPurpose;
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
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import org.awaitility.Awaitility;
import org.awaitility.core.ConditionTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

final class GameRowLockGate implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);

    /**
     * The sessions in the transitive blocking chain behind a session. A second queued writer is
     * blocked by the first writer's tuple lock, not by the holder, so direct blockers alone undercount.
     */
    private static final String WAITERS_BEHIND_SQL = "with recursive chain(pid) as ("
            + " select ? union"
            + " select a.pid from pg_stat_activity a join chain c on c.pid = any(pg_blocking_pids(a.pid)))"
            + " select pid from chain where pid <> ?";

    private static final String LOCK_WAITS_BEHIND_HOLDER_SQL = "with recursive chain(pid) as ("
            + " select ? union"
            + " select a.pid from pg_stat_activity a join chain c on c.pid = any(pg_blocking_pids(a.pid)))"
            + " select a.query from pg_stat_activity a join chain c on c.pid = a.pid"
            + " where a.pid <> ? and a.wait_event_type = 'Lock'";

    private static final Duration MAX_HOLD = Duration.ofSeconds(30);

    private final TransactionTemplate transactionTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final Runnable lockStep;
    private final String label;
    private final boolean rollBackOnRelease;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final CountDownLatch locked = new CountDownLatch(1);
    private final CountDownLatch released = new CountDownLatch(1);
    private Future<?> holder;
    private volatile Integer holderPid;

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
        this(transactionManager, jdbcTemplate, lockStep, label, false);
    }

    private GameRowLockGate(
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbcTemplate,
            Runnable lockStep,
            String label,
            boolean rollBackOnRelease) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.jdbcTemplate = jdbcTemplate;
        this.lockStep = lockStep;
        this.label = label;
        this.rollBackOnRelease = rollBackOnRelease;
    }

    static GameRowLockGate forResourceMetadata(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Long resourceId) {
        return new GameRowLockGate(
                transactionManager,
                jdbcTemplate,
                () -> jdbcTemplate.queryForObject(
                        "select id from resource_metadata where id = ? for update", Long.class, resourceId),
                "Resource " + resourceId);
    }

    static GameRowLockGate forOwnerSlot(
            PlatformTransactionManager transactionManager,
            AdvisoryLock advisoryLock,
            JdbcTemplate jdbcTemplate,
            UploadPurpose purpose,
            Long ownerEntityId) {
        return new GameRowLockGate(
                transactionManager,
                jdbcTemplate,
                () -> advisoryLock.lock(List.of(purpose.slotKey(ownerEntityId))),
                purpose + " slot");
    }

    static GameRowLockGate holdingCommunity(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, Long communityId) {
        return holding(
                transactionManager,
                jdbcTemplate,
                "community " + communityId,
                () -> jdbcTemplate.queryForObject(
                        "select id from community where id = ? for update", Long.class, communityId));
    }

    static GameRowLockGate holding(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, String label, Runnable step) {
        return new GameRowLockGate(transactionManager, jdbcTemplate, step, label);
    }

    static GameRowLockGate holdingThenRollingBack(
            PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, String label, Runnable step) {
        return new GameRowLockGate(transactionManager, jdbcTemplate, step, label, true);
    }

    void hold() throws InterruptedException {
        holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            lockStep.run();
            holderPid = jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
            locked.countDown();
            try {
                if (!released.await(MAX_HOLD.toMillis(), TimeUnit.MILLISECONDS)) {
                    throw new IllegalStateException(label + " was held for " + MAX_HOLD + " without release");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (rollBackOnRelease) {
                status.setRollbackOnly();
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

    void awaitWaiters(int n) {
        awaitWaitersOr(n, () -> false);
    }

    private void awaitWaitersOr(int n, BooleanSupplier enough) {
        Awaitility.await()
                .atMost(TIMEOUT)
                .pollInterval(Duration.ofMillis(20))
                .until(() -> enough.getAsBoolean() || waitersBehind(holderPid).size() >= n);
    }

    private List<Integer> waitersBehind(Integer pid) {
        return jdbcTemplate.queryForList(WAITERS_BEHIND_SQL, Integer.class, pid, pid);
    }

    void awaitWaiterOn(String sqlFragment) {
        awaitWaitersOn(sqlFragment, 1);
    }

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

    void release() throws InterruptedException, ExecutionException, TimeoutException {
        released.countDown();
        if (holder != null) {
            holder.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    List<String> runInQueueOrder(Callable<String> first, Callable<String> second) throws Exception {
        return runInQueueOrder(first, second, () -> {});
    }

    List<String> runInQueueOrder(Callable<String> first, Callable<String> second, Runnable whileBothWait)
            throws Exception {
        return runBehindTheHolder(first, second, (firstPid, queued) -> {
            awaitWaitersOr(2, queued::isDone);
            if (queued.state() != Future.State.FAILED) {
                requireWaiterBehind(firstPid);
                whileBothWait.run();
            }
        });
    }

    List<String> runSecondWhileFirstWaits(Callable<String> first, Callable<String> second) throws Exception {
        return runBehindTheHolder(first, second, (firstPid, queued) -> {
            awaitWaitersOr(2, queued::isDone);
            if (!queued.isDone()) {
                requireWaiterBehind(firstPid);
            }
        });
    }

    List<String> runBothAtOnceInAnyOrder(Callable<String> one, Callable<String> other) throws Exception {
        return runBehindTheHolder(one, other, (_, _) -> awaitWaiters(2));
    }

    private void requireWaiterBehind(Integer firstPid) {
        if (waitersBehind(firstPid).isEmpty()) {
            throw new AssertionError(label + ": the second request does not wait behind the first, so either can have"
                    + " its turn first. Hold the row where the product decides between the two, or use"
                    + " runBothAtOnceInAnyOrder if the test accepts either order.");
        }
    }

    private List<String> runBehindTheHolder(
            Callable<String> first, Callable<String> second, BiConsumer<Integer, Future<String>> awaitSecond)
            throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> firstResult;
            Future<String> secondResult;
            // Release before the pool closes: closing waits for the queued requests, which wait on the gate.
            try {
                hold();
                firstResult = pool.submit(first);
                awaitWaiters(1);
                Integer firstPid = waitersBehind(holderPid).getFirst();
                secondResult = pool.submit(second);
                awaitSecond.accept(firstPid, secondResult);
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
