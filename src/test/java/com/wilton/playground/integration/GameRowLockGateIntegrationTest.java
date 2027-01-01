package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GameRowLockGateIntegrationTest extends AbstractIntegrationTest {

    private static final String SHARE = "share";
    private static final String CHANGE = "no key update";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private final List<String> turns = new CopyOnWriteArrayList<>();
    private Long rowId;

    @BeforeEach
    void aRow() {
        rowId = getCurrentUserId(authenticatedTester("gate-row"));
    }

    @ParameterizedTest
    @CsvSource({CHANGE + "," + CHANGE, CHANGE + "," + SHARE, SHARE + "," + CHANGE})
    void twoThatQueue_haveTheirTurnsInThatOrder(String firstLock, String secondLock) throws Exception {
        try (GameRowLockGate gate = holdingTheRow()) {
            assertThat(gate.runInQueueOrder(request("first", firstLock), request("second", secondLock)))
                    .containsExactly("first", "second");
        }

        assertThat(turns).containsExactly("first", "second");
    }

    @Test
    void twoThatOnlyShareTheRow_haveNoOrder() throws Exception {
        assertNoOrder(request("first", SHARE), request("second", SHARE));
    }

    @Test
    void aFirstThatSharedTheRowBefore_doesNotQueue_soThereIsNoOrder() throws Exception {
        assertNoOrder(request("first", "key share", CHANGE), request("second", CHANGE));
    }

    @Test
    void twoThatOnlyShareTheRow_bothHaveTheirTurn_whereAnyOrderIsAccepted() throws Exception {
        try (GameRowLockGate gate = holdingTheRow()) {
            assertThat(gate.runBothAtOnceInAnyOrder(request("one", SHARE), request("other", SHARE)))
                    .containsExactly("one", "other");
        }

        assertThat(turns).containsExactlyInAnyOrder("one", "other");
    }

    @Test
    void aSecondThatOnlyReads_doesNotWait_soThereIsNoOrder() throws Exception {
        try (GameRowLockGate gate = holdingTheRow()) {
            assertThatThrownBy(() -> gate.runInQueueOrder(request("first", CHANGE), request("second")))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("does not wait behind the first");
        }
    }

    @Test
    void aSecondThatFailsInsteadOfWaiting_failsWithItsOwnError() throws Exception {
        IllegalStateException failure = new IllegalStateException("the second request failed");

        try (GameRowLockGate gate = holdingTheRow()) {
            assertThatThrownBy(() -> gate.runInQueueOrder(request("first", CHANGE), () -> {
                        throw failure;
                    }))
                    .isInstanceOf(ExecutionException.class)
                    .hasCause(failure);
        }
    }

    private void assertNoOrder(Callable<String> first, Callable<String> second) throws Exception {
        try (GameRowLockGate gate = holdingTheRow()) {
            assertThatThrownBy(() -> gate.runInQueueOrder(first, second))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("does not wait behind the first");
        }
        try (GameRowLockGate gate = holdingTheRow()) {
            assertThatThrownBy(() -> gate.runSecondWhileFirstWaits(first, second))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageContaining("does not wait behind the first");
        }
    }

    private GameRowLockGate holdingTheRow() {
        return GameRowLockGate.holding(transactionManager, jdbc, "row", () -> lockRow(CHANGE));
    }

    private Callable<String> request(String name, String... locks) {
        return () -> new TransactionTemplate(transactionManager).execute(_ -> {
            for (String lock : locks) {
                lockRow(lock);
            }
            turns.add(name);
            return name;
        });
    }

    private void lockRow(String lock) {
        jdbc.queryForObject("select id from playground_user where id = ? for " + lock, Long.class, rowId);
    }
}
