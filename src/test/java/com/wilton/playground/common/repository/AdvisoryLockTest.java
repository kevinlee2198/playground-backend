package com.wilton.playground.common.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.PersistenceExceptionTranslationAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Import(AdvisoryLock.class)
@ImportAutoConfiguration(PersistenceExceptionTranslationAutoConfiguration.class)
class AdvisoryLockTest extends AbstractDataJpaTest {

    private static final String GRANTED_TO =
            "select count(*) from pg_locks where locktype = 'advisory' and granted and pid = ?";

    @Autowired
    private AdvisoryLock advisoryLock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void lock_outsideATransaction_throws() {
        TransactionTemplate noTransaction = new TransactionTemplate(transactionManager);
        noTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);

        assertThatThrownBy(() -> noTransaction.executeWithoutResult(_ -> advisoryLock.lock(List.of("a"))))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void lock_takesOneAdvisoryLockPerDistinctHash() {
        advisoryLock.lock(List.of("a", "b", "a"));

        assertThat(jdbc.queryForObject(
                        "select count(*) from pg_locks where locktype = 'advisory' and pid = pg_backend_pid()",
                        Long.class))
                .isEqualTo(2);
    }

    @Test
    void lock_noNames_runsNoQuery() {
        EntityManager entityManager = mock(EntityManager.class);

        new AdvisoryLock(entityManager).lock(List.of());

        verifyNoInteractions(entityManager);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void lock_isHeldUntilTheTransactionEnds() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        TransactionTemplate other = newTransaction();

        Integer holderPid = transaction.execute(_ -> {
            advisoryLock.lock(List.of("a"));
            Boolean taken = other.execute(_ -> tryLock("a"));
            assertThat(taken)
                    .as("another transaction cannot take it while the holder's transaction runs")
                    .isFalse();
            return jdbc.queryForObject("select pg_backend_pid()", Integer.class);
        });

        assertThat(jdbc.queryForObject(GRANTED_TO, Long.class, holderPid))
                .as("the holder's session keeps no advisory lock once its transaction ends")
                .isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void lock_takesTheNamesInHashOrder_whateverTheOrderGiven() throws Exception {
        List<String> byHashDescending = IntStream.range(0, 20)
                .mapToObj(i -> "name-" + i)
                .sorted(Comparator.comparing(this::hash).reversed())
                .toList();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> all = transaction.execute(_ -> {
                advisoryLock.lock(List.of(byHashDescending.getFirst()));
                Future<?> waiter =
                        pool.submit(() -> transaction.executeWithoutResult(_ -> advisoryLock.lock(byHashDescending)));
                Integer waiterPid = awaitAdvisoryLockWaiter();
                assertThat(jdbc.queryForObject(GRANTED_TO, Long.class, waiterPid))
                        .as("waiting on the highest hash, the waiter already holds every lower one")
                        .isEqualTo(byHashDescending.size() - 1);
                return waiter;
            });
            all.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void lock_pastTheLockTimeout_throwsPessimisticLockingFailure() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        TransactionTemplate other = newTransaction();

        transaction.executeWithoutResult(_ -> {
            advisoryLock.lock(List.of("a"));
            assertThatThrownBy(() -> other.executeWithoutResult(_ -> {
                        jdbc.execute("set local lock_timeout = '50ms'");
                        advisoryLock.lock(List.of("a"));
                    }))
                    .isInstanceOf(PessimisticLockingFailureException.class);
        });
    }

    private TransactionTemplate newTransaction() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    private Boolean tryLock(String name) {
        return jdbc.queryForObject("select pg_try_advisory_xact_lock(hashtextextended(?, 0))", Boolean.class, name);
    }

    private Long hash(String name) {
        return jdbc.queryForObject("select hashtextextended(?, 0)", Long.class, name);
    }

    private Integer awaitAdvisoryLockWaiter() {
        return Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(20))
                .until(
                        () -> jdbc.queryForList(
                                "select pid from pg_locks where locktype = 'advisory' and not granted", Integer.class),
                        pids -> pids.size() == 1)
                .getFirst();
    }
}
