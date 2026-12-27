package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.test.TestConstants.GAME_1_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.OverlappingPublishes;
import com.wilton.playground.common.test.OverlappingPublishes.Target;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.dto.event.GameChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriberRoleLostEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.Disposable;
import reactor.core.Exceptions;
import reactor.test.StepVerifier;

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

    private void commitChangeOf(Long gameId) {
        commit(() -> publisher.pushGameChanged(gameId));
    }

    private static void pushTennisStats(GameEventPublisherImpl publisher, Long gameId) {
        publisher.pushStatsChanged(gameId, StatCategory.TENNIS, List::of);
    }

    private List<GameSubscriptionEvent> receivedOf(Long gameId) {
        return receivedOf(gameId, SUBSCRIBER_ID);
    }

    private List<GameSubscriptionEvent> receivedOf(Long gameId, Long subscriberId) {
        List<GameSubscriptionEvent> received = new ArrayList<>();
        publisher.subscribe(gameId, subscriberId).subscribe(received::add);
        return received;
    }

    @Nested
    class RoleLost {
        @Test
        void reachesThatPersonAlone_inEveryGameTheyFollow_beforeTheOtherEvents_andRaisesNothing() {
            List<GameSubscriptionEvent> firstGame = receivedOf(1L);
            List<GameSubscriptionEvent> secondGame = receivedOf(2L);
            List<GameSubscriptionEvent> ofSomeoneElse = receivedOf(1L, 8L);

            commit(() -> {
                pushTennisStats(publisher, 1L);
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
        void ofSomeoneElse_takesNoPlaceInTheEventsThatWait() {
            StepVerifier.create(publisher.subscribe(1L, SUBSCRIBER_ID), 0)
                    .expectSubscription()
                    .then(() -> {
                        for (long other = 1000; other < 1300; other++) {
                            Long otherId = other;
                            commit(() -> publisher.pushRoleLost(otherId));
                        }
                        commitChangeOf(1L);
                    })
                    .thenRequest(Long.MAX_VALUE)
                    .expectNext(new GameChangedEvent(1L))
                    .thenCancel()
                    .verify(Duration.ofSeconds(5));
        }
    }

    @Nested
    class Revisions {
        @Test
        void statsChangedEvent_raisesNothing() {
            commit(() -> pushTennisStats(publisher, 1L));

            verifyNoInteractions(gameRepository);
        }

        @Test
        void severalChangesInOneTransaction_areOneEvent_andOneRevision() {
            List<GameSubscriptionEvent> received = receivedOf(1L);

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
                pushTennisStats(publisher, 10L);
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
    class Subscribe {
        @Test
        void subscribe_isolatesGameIds() {
            List<GameSubscriptionEvent> received = receivedOf(1L);

            commit(() -> {
                publisher.pushGameChanged(2L);
                publisher.pushGameChanged(1L);
            });

            assertThat(received).extracting(GameSubscriptionEvent::gameId).containsExactly(1L);
        }

        @Test
        void eventNobodyListenedTo_isNotKeptForTheNextSubscriber() {
            commitChangeOf(1L);

            assertReceivesOnlyTheNextEvent();
        }

        @Test
        void eventAfterEveryoneLeft_isNotKeptForTheNextSubscriber() {
            Disposable first = publisher.subscribe(1L, SUBSCRIBER_ID).subscribe();
            Disposable second = publisher.subscribe(1L, SUBSCRIBER_ID).subscribe();
            first.dispose();
            second.dispose();
            commitChangeOf(1L);

            assertReceivesOnlyTheNextEvent();
        }

        @Test
        void fluxNobodySubscribesTo_keepsNothing() {
            publisher.subscribe(1L, SUBSCRIBER_ID);
            commitChangeOf(1L);

            assertReceivesOnlyTheNextEvent();
        }

        @Test
        void subscriberLeaves_theOtherKeepsReceiving() {
            Disposable leaver = publisher.subscribe(1L, SUBSCRIBER_ID).subscribe();
            List<GameSubscriptionEvent> received = receivedOf(1L);

            leaver.dispose();

            commitChangeOf(1L);
            assertThat(received).hasSize(1);
        }

        @Test
        void lastSubscriberLeavesWhileANewcomerIsAttaching_theNewcomerKeepsReceiving() {
            Disposable leaver = publisher.subscribe(1L, SUBSCRIBER_ID).subscribe();
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher
                    .subscribe(1L, SUBSCRIBER_ID)
                    .doOnSubscribe(_ -> leaver.dispose())
                    .subscribe(received::add);

            commitChangeOf(1L);

            assertThat(leaver.isDisposed()).isTrue();
            assertThat(received).hasSize(1);
        }

        @Test
        void eventWhileTheOnlySubscriberIsAttaching_isReceived() {
            List<GameSubscriptionEvent> received = new ArrayList<>();

            publisher
                    .subscribe(1L, SUBSCRIBER_ID)
                    .doOnSubscribe(_ -> commitChangeOf(1L))
                    .subscribe(received::add);

            assertThat(received).hasSize(1);
        }

        @Test
        void subscriberThatFallsBehind_isEndedWithAnError_andTheOthersMissNothing() {
            List<GameSubscriptionEvent> received = receivedOf(1L);
            List<GameSubscriptionEvent> receivedBehind = new ArrayList<>();

            StepVerifier.create(publisher.subscribe(1L, SUBSCRIBER_ID).doOnNext(receivedBehind::add), 0)
                    .expectSubscription()
                    .then(() -> commitStatsEvents(1L, 300))
                    .thenRequest(Long.MAX_VALUE)
                    .expectNextCount(256)
                    .expectErrorMatches(Exceptions::isOverflow)
                    .verify(Duration.ofSeconds(5));

            assertThat(received).hasSize(300).doesNotHaveDuplicates();
            assertThat(receivedBehind).isEqualTo(received.subList(0, 256));
        }

        @Test
        void subscriberThatFallsBehind_isLoggedOnce_withoutTheGame() {
            assertThat(warningsDuring(() -> StepVerifier.create(publisher.subscribe(987654321L, SUBSCRIBER_ID), 0)
                            .expectSubscription()
                            .then(() -> commitStatsEvents(987654321L, 300))
                            .thenRequest(Long.MAX_VALUE)
                            .expectNextCount(256)
                            .expectErrorMatches(Exceptions::isOverflow)
                            .verify(Duration.ofSeconds(5))))
                    .singleElement(InstanceOfAssertFactories.STRING)
                    .contains("GameStatsChangedEvent")
                    .doesNotContain("987654321");
        }

        private void commitStatsEvents(Long gameId, int count) {
            commit(() -> {
                for (int i = 0; i < count; i++) {
                    pushTennisStats(publisher, gameId);
                }
            });
        }

        private static List<String> warningsDuring(Runnable action) {
            Logger logger = (Logger) LoggerFactory.getLogger(GameEventPublisherImpl.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            try {
                action.run();
            } finally {
                logger.detachAppender(appender);
            }
            return appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
        }

        private void assertReceivesOnlyTheNextEvent() {
            List<GameSubscriptionEvent> received = receivedOf(1L);
            assertThat(received).isEmpty();

            commitChangeOf(1L);

            assertThat(received).hasSize(1);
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
            publisher.subscribe(1L, SUBSCRIBER_ID).subscribe(received::add);
            publisher.subscribe(2L, SUBSCRIBER_ID).subscribe(received::add);

            publisher.pushGameChanged(1L);
            pushTennisStats(publisher, 1L);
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
        void pushStatsChanged_readsTheRowsOnceForEverySubscriber_andNotBeforeTheFirstAsks() {
            AtomicInteger reads = new AtomicInteger();
            PlayerStats row = () -> 7L;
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
            List<GameSubscriptionEvent> received = receivedOf(1L);

            publisher.pushGameChanged(1L);
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            synchronizations.forEach(
                    synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

            assertThat(synchronizations).hasSize(1);
            assertThat(received).isEmpty();
        }
    }

    @Nested
    class ConcurrentPublishes {

        @Test
        void twoThreadsPublishingToOneGameAtOnce_subscriberReceivesEveryEvent() throws Exception {
            OverlappingPublishes.assertBothArrive(StatCategory.TENNIS, StatCategory.VOLLEYBALL, () -> {
                GameEventPublisherImpl publisher = new GameEventPublisherImpl(gameRepository);
                return new Target<>(
                        publisher
                                .subscribe(GAME_1_ID, SUBSCRIBER_ID)
                                .ofType(GameStatsChangedEvent.class)
                                .map(GameStatsChangedEvent::category),
                        category -> commit(() -> publisher.pushStatsChanged(GAME_1_ID, category, List::of)));
            });
        }
    }
}
