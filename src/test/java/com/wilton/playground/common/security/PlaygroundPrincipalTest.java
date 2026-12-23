package com.wilton.playground.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.test.TestConstants;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PlaygroundPrincipalTest {

    private final PlaygroundPrincipal principal = TestConstants.principal(7L);
    private final AtomicInteger loads = new AtomicInteger();

    @AfterEach
    void noTransaction() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void getAttribute_outsideATransaction_loadsOnce() {
        assertThat(load()).isEqualTo(1);
        assertThat(load()).isEqualTo(1);
    }

    @Test
    void getAttribute_inAReadOnlyTransaction_loadsOnce() {
        inATransaction(true);

        assertThat(load()).isEqualTo(1);
        assertThat(load()).isEqualTo(1);
    }

    @Test
    void getAttribute_inATransactionThatCanWrite_loadsEveryTime_andKeepsNothing() {
        assertThat(load()).isEqualTo(1);
        inATransaction(false);

        assertThat(load()).isEqualTo(2);
        assertThat(load()).isEqualTo(3);
        assertThat(principal.attributes()).containsEntry("key", 1);
    }

    private Integer load() {
        return principal.getAttribute("key", loads::incrementAndGet);
    }

    private static void inATransaction(boolean readOnly) {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(readOnly);
    }
}
