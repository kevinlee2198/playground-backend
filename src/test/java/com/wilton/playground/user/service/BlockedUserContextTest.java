package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.user.repository.UserBlockRepository;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class BlockedUserContextTest {

    private static final Long PRINCIPAL_ID = 1L;

    private static final Duration SECOND_CALL_TIMEOUT = Duration.ofSeconds(5);

    private BlockedUserContext blockedUserContext;

    @Mock
    private UserBlockRepository userBlockRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        blockedUserContext = new BlockedUserContextImpl(PRINCIPAL_ID, userBlockRepository);
    }

    private void stubCounterparts(Long... ids) {
        when(userBlockRepository.findCounterpartIdsOf(PRINCIPAL_ID)).thenReturn(Set.of(ids));
    }

    @Nested
    class GetBlockedUserIds {

        @Test
        void returnsEmptySetWhenNoBlockedUsers() {
            stubCounterparts();

            assertThat(blockedUserContext.getBlockedUserIds()).isEmpty();
        }

        @Test
        void returnsTheCounterpartIds() {
            stubCounterparts(10L, 20L);

            assertThat(blockedUserContext.getBlockedUserIds()).containsExactlyInAnyOrder(10L, 20L);
        }

        @Test
        void firstUse_loadsWithOneCounterpartQuery_secondUseDoesNot() {
            stubCounterparts(10L);

            blockedUserContext.getBlockedUserIds();
            blockedUserContext.isBlocked(10L);

            verify(userBlockRepository, times(1)).findCounterpartIdsOf(PRINCIPAL_ID);
        }

        @Test
        void neverUsed_neverLoaded() {
            new BlockedUserContextImpl(PRINCIPAL_ID, userBlockRepository);

            verifyNoInteractions(userBlockRepository);
        }

        @Test
        void concurrentFirstUse_noMonitorHeldWhileLoading() {
            AtomicInteger calls = new AtomicInteger();
            CountDownLatch secondCall = new CountDownLatch(1);
            AtomicBoolean firstCallSawTheSecond = new AtomicBoolean();
            when(userBlockRepository.findCounterpartIdsOf(PRINCIPAL_ID)).thenAnswer(invocation -> {
                if (calls.incrementAndGet() == 1) {
                    firstCallSawTheSecond.set(secondCall.await(SECOND_CALL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS));
                    return Set.of(10L);
                }
                secondCall.countDown();
                return Set.of(20L);
            });

            try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
                CompletableFuture<Set<Long>> first =
                        CompletableFuture.supplyAsync(blockedUserContext::getBlockedUserIds, threads);
                CompletableFuture<Set<Long>> second =
                        CompletableFuture.supplyAsync(blockedUserContext::getBlockedUserIds, threads);

                assertThat(first.join() == second.join())
                        .as("both callers get the same set instance")
                        .isTrue();
                assertThat(first.join() == blockedUserContext.getBlockedUserIds())
                        .as("the shared set is the one the context kept")
                        .isTrue();
            }
            assertThat(firstCallSawTheSecond)
                    .as("the second thread reached the query while the first was loading")
                    .isTrue();
        }
    }

    @Nested
    class ForPrincipal {

        private final PlaygroundPrincipal principal = TestConstants.principal(PRINCIPAL_ID);

        private BlockedUserContext.Factory factory;

        @BeforeEach
        void setUp() {
            factory = new BlockedUserContextFactory(userBlockRepository);
        }

        @Test
        void samePrincipal_loadsOnce_howeverOftenItIsAsked() {
            stubCounterparts(10L);

            assertThat(factory.forPrincipal(principal).getBlockedUserIds()).containsExactly(10L);
            assertThat(factory.forPrincipal(principal).getBlockedUserIds()).containsExactly(10L);

            verify(userBlockRepository, times(1)).findCounterpartIdsOf(PRINCIPAL_ID);
        }

        @Test
        void copyWithEmptyAttributes_loadsAgain() {
            stubCounterparts(10L);
            factory.forPrincipal(principal).getBlockedUserIds();
            stubCounterparts(20L);

            assertThat(factory.forPrincipal(principal.withEmptyAttributes()).getBlockedUserIds())
                    .containsExactly(20L);
        }

        @Test
        void anonymous_hasNoBlocks_andNoneAreLoaded() {
            BlockedUserContext context = factory.forPrincipal(SecurityUtil.getAnonymousUser());

            assertThat(context.getBlockedUserIds()).isEmpty();
            verifyNoInteractions(userBlockRepository);
        }
    }

    @Nested
    class Empty {

        @Test
        void returnsEmptyBlockedIds() {
            assertThat(BlockedUserContext.empty().getBlockedUserIds()).isEmpty();
        }

        @Test
        void isNotBlocked() {
            assertThat(BlockedUserContext.empty().isBlocked(99L)).isFalse();
        }
    }

    @Nested
    class OrEmpty {

        @Test
        void returnsContextWhenNonNull() {
            assertThat(BlockedUserContext.orEmpty(blockedUserContext)).isSameAs(blockedUserContext);
        }

        @Test
        void returnsEmptyWhenNull() {
            BlockedUserContext result = BlockedUserContext.orEmpty(null);
            assertThat(result.getBlockedUserIds()).isEmpty();
        }
    }

    @Nested
    class IsBlocked {

        @Test
        void returnsTrueForBlockedUser() {
            stubCounterparts(10L);

            assertThat(blockedUserContext.isBlocked(10L)).isTrue();
        }

        @Test
        void returnsFalseForNonBlockedUser() {
            stubCounterparts(10L);

            assertThat(blockedUserContext.isBlocked(99L)).isFalse();
        }
    }
}
