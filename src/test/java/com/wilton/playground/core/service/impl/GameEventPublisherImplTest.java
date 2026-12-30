package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.wilton.playground.common.shared.AthleteStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.dto.event.GameAudienceChangedEvent;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriberRoleLostEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionStartedEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class GameEventPublisherImplTest {
    private static final Long SUBSCRIBER_ID = 7L;

    @Mock
    private GameRepository gameRepository;

    private GameEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        publisher = new GameEventPublisherImpl(gameRepository);
    }

    private static void commit(Runnable pushes) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            pushes.run();
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            synchronizations.forEach(synchronization -> synchronization.beforeCommit(false));
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private void pushTennisStats(Long gameId) {
        publisher.pushStatsChanged(gameId, StatCategory.TENNIS, List::of);
    }

    private List<GameSubscriptionEvent> receivedAfterTheStartedEventOf(Long gameId) {
        return receivedAfterTheStartedEventOf(gameId, SUBSCRIBER_ID);
    }

    private List<GameSubscriptionEvent> receivedAfterTheStartedEventOf(Long gameId, Long subscriberId) {
        List<GameSubscriptionEvent> received = new ArrayList<>();
        publisher.subscribe(gameId, subscriberId).skip(1).subscribe(received::add);
        return received;
    }

    @Test
    void subscriber_getsTheStartedEvent_thenTheChanges() {
        List<GameSubscriptionEvent> received = new ArrayList<>();
        publisher.subscribe(1L, SUBSCRIBER_ID).subscribe(received::add);

        commit(() -> publisher.pushGameChanged(1L));

        assertThat(received).containsExactly(new GameSubscriptionStartedEvent(1L), new GameChangedEvent(1L));
    }

    @Test
    void roleLost_reachesThatPersonAlone_inEveryGameTheyFollow_beforeTheOtherEvents_andRaisesNothing() {
        List<GameSubscriptionEvent> firstGame = receivedAfterTheStartedEventOf(1L);
        List<GameSubscriptionEvent> secondGame = receivedAfterTheStartedEventOf(2L);
        List<GameSubscriptionEvent> ofSomeoneElse = receivedAfterTheStartedEventOf(1L, 8L);

        commit(() -> {
            pushTennisStats(1L);
            publisher.pushRoleLost(SUBSCRIBER_ID);
            publisher.pushRoleLost(SUBSCRIBER_ID);
        });

        assertThat(firstGame)
                .hasSize(2)
                .startsWith(new GameSubscriberRoleLostEvent(1L, SUBSCRIBER_ID))
                .last()
                .isInstanceOf(GameStatsChangedEvent.class);
        assertThat(secondGame).containsExactly(new GameSubscriberRoleLostEvent(2L, SUBSCRIBER_ID));
        assertThat(ofSomeoneElse).singleElement().isInstanceOf(GameStatsChangedEvent.class);
        verifyNoInteractions(gameRepository);
    }

    @Test
    void audienceChanged_reachesEverySubscriberOfTheseGames_beforeTheOtherEvents_andRaisesNothing() {
        List<GameSubscriptionEvent> signedIn = receivedAfterTheStartedEventOf(1L);
        List<GameSubscriptionEvent> visitor = receivedAfterTheStartedEventOf(1L, null);
        List<GameSubscriptionEvent> anotherGame = receivedAfterTheStartedEventOf(2L);

        commit(() -> {
            pushTennisStats(1L);
            publisher.pushAudienceChanged(List.of(1L, 3L));
            publisher.pushAudienceChanged(List.of(1L));
        });

        for (List<GameSubscriptionEvent> received : List.of(signedIn, visitor)) {
            assertThat(received)
                    .hasSize(2)
                    .startsWith(new GameAudienceChangedEvent(1L))
                    .last()
                    .isInstanceOf(GameStatsChangedEvent.class);
        }
        assertThat(anotherGame).isEmpty();
        verifyNoInteractions(gameRepository);
    }

    @Nested
    class Revisions {
        @Test
        void statsChangedEvent_raisesNothing() {
            commit(() -> pushTennisStats(1L));

            verifyNoInteractions(gameRepository);
        }

        @Test
        void severalChangesInOneTransaction_areOneEvent_andOneRevision() {
            List<GameSubscriptionEvent> received = receivedAfterTheStartedEventOf(1L);

            commit(() -> {
                publisher.pushGameChanged(1L);
                publisher.pushGameChanged(1L);
                publisher.pushGameChanged(1L);
            });

            assertThat(received).singleElement().isInstanceOf(GameChangedEvent.class);
            verify(gameRepository, times(1)).raiseRevisions(new Long[] {1L});
            verifyNoMoreInteractions(gameRepository);
        }

        @Test
        void severalGames_areLockedInAscendingIdOrder_whateverTheEventOrder() {
            commit(() -> {
                publisher.pushGameChanged(300L);
                publisher.pushGameChanged(20L);
                publisher.pushGameChanged(300L);
                pushTennisStats(10L);
                publisher.pushGameChanged(100L);
            });

            verify(gameRepository, times(1)).raiseRevisions(new Long[] {20L, 100L, 300L});
            verifyNoMoreInteractions(gameRepository);
        }

        @Test
        void withoutATransaction_fails() {
            assertThatThrownBy(() -> publisher.pushGameChanged(1L)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    class Push {
        @BeforeEach
        void setUp() {
            TransactionSynchronizationManager.initSynchronization();
        }

        @AfterEach
        void tearDown() {
            TransactionSynchronizationManager.clearSynchronization();
        }

        @Test
        void eventsArriveInTheOrderOfTheirFirstPush_andOnlyAfterCommit() {
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher.subscribe(1L, SUBSCRIBER_ID).skip(1).subscribe(received::add);
            publisher.subscribe(2L, SUBSCRIBER_ID).skip(1).subscribe(received::add);

            publisher.pushGameChanged(1L);
            pushTennisStats(1L);
            publisher.pushGameChanged(1L);
            publisher.pushGameChanged(2L);
            assertThat(received).isEmpty();
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            assertThat(received)
                    .extracting(GameSubscriptionEvent::gameId, Object::getClass)
                    .containsExactly(
                            tuple(1L, GameChangedEvent.class),
                            tuple(1L, GameStatsChangedEvent.class),
                            tuple(2L, GameChangedEvent.class));
        }

        @Test
        void roleLost_isSentOnlyAfterCommit() {
            List<GameSubscriptionEvent> received = receivedAfterTheStartedEventOf(1L);

            publisher.pushRoleLost(SUBSCRIBER_ID);
            assertThat(received).isEmpty();
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            assertThat(received).containsExactly(new GameSubscriberRoleLostEvent(1L, SUBSCRIBER_ID));
        }

        @Test
        void pushStatsChanged_readsTheRowsOnceForEverySubscriber_andNotBeforeTheFirstAsks() {
            AtomicInteger reads = new AtomicInteger();
            AthleteStats row = new AthleteStats() {};
            List<GameStatsChangedEvent> received = new ArrayList<>();
            publisher
                    .subscribe(1L, SUBSCRIBER_ID)
                    .ofType(GameStatsChangedEvent.class)
                    .subscribe(received::add);
            publisher
                    .subscribe(1L, SUBSCRIBER_ID)
                    .ofType(GameStatsChangedEvent.class)
                    .subscribe(received::add);

            publisher.pushStatsChanged(1L, StatCategory.TENNIS, () -> {
                reads.incrementAndGet();
                return List.of(row);
            });
            assertThat(received).isEmpty();
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            assertThat(received)
                    .hasSize(2)
                    .extracting(GameStatsChangedEvent::category)
                    .containsOnly(StatCategory.TENNIS);
            assertThat(reads).hasValue(0);
            assertThat(received.getFirst().rows().get())
                    .hasSize(1)
                    .isSameAs(received.getLast().rows().get());
            assertThat(reads).hasValue(1);
        }

        @Test
        void rolledBack_pushesNothing() {
            List<GameSubscriptionEvent> received = receivedAfterTheStartedEventOf(1L);

            publisher.pushGameChanged(1L);
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            synchronizations.forEach(
                    synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

            assertThat(synchronizations).hasSize(1);
            assertThat(received).isEmpty();
        }
    }
}
