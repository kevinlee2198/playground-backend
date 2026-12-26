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
import com.wilton.playground.core.domain.ParticipationType;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantAddedEvent;
import com.wilton.playground.core.service.dto.event.GameParticipantRemovedEvent;
import com.wilton.playground.core.service.dto.event.GameResultChangedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameScoreUpdatedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameStatsChangedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.core.service.dto.event.GameUpdatedEvent;
import com.wilton.playground.core.service.dto.event.TeamRosterUpdatedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.Disposable;
import reactor.core.Exceptions;
import reactor.test.StepVerifier;

class GameEventPublisherImplTest {

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameRepository gameRepository;

    private GameEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        publisher = new GameEventPublisherImpl(applicationEventPublisher, gameRepository);
    }

    private static void commit(GameEventPublisherImpl publisher, GameSubscriptionEvent... events) {
        TransactionSynchronizationManager.initSynchronization();
        try {
            for (GameSubscriptionEvent event : events) {
                publisher.pushAfterCommit(event);
            }
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            synchronizations.forEach(synchronization -> synchronization.beforeCommit(false));
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private static GameStatsChangedEvent statsChanged(Long gameId) {
        return new GameStatsChangedEvent(gameId, Instant.now(), StatCategory.TENNIS, List::of);
    }

    private static Stream<GameSubscriptionEvent> eventsThatChangeTheGame() {
        Instant now = Instant.now();
        return Stream.of(
                new GameStartedEvent(1L, now),
                new GameEndedEvent(1L, now),
                new GameResultsFinalizedEvent(1L, now),
                new GameResultsUnfinalizedEvent(1L, now),
                new GameResultChangedEvent(1L, now),
                new GameCancelledEvent(1L, 7L, null, 3L, null, now),
                new GameScoreUpdatedEvent(1L, now),
                new GameParticipantAddedEvent(1L, now, 5L, ParticipationType.TEAM),
                new GameParticipantRemovedEvent(1L, now, 5L),
                new TeamRosterUpdatedEvent(1L, now, 5L),
                new GameUpdatedEvent(1L, now));
    }

    @Nested
    class Revisions {
        @ParameterizedTest
        @MethodSource("com.wilton.playground.core.service.impl.GameEventPublisherImplTest#eventsThatChangeTheGame")
        void eventThatChangesTheGame_raisesItsRevision(GameSubscriptionEvent event) {
            commit(publisher, event);

            verify(gameRepository).raiseRevisions(new Long[] {1L});
        }

        @Test
        void statsChangedEvent_raisesNothing() {
            commit(publisher, statsChanged(1L));

            verifyNoInteractions(gameRepository);
        }

        @Test
        void severalEventsInOneTransaction_raiseEachGameOnce_inAscendingIdOrder() {
            commit(
                    publisher,
                    new GameStartedEvent(300L, Instant.now()),
                    new GameStartedEvent(20L, Instant.now()),
                    new GameEndedEvent(300L, Instant.now()),
                    statsChanged(10L),
                    new GameStartedEvent(100L, Instant.now()));

            verify(gameRepository, times(1)).raiseRevisions(new Long[] {20L, 100L, 300L});
            verifyNoMoreInteractions(gameRepository);
        }

        @Test
        void withoutATransaction_fails() {
            assertThatThrownBy(() -> publisher.pushAfterCommit(new GameStartedEvent(1L, Instant.now())))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    class Subscribe {
        @Test
        void subscribe_receivesPublishedEvents() {
            var event = new GameStartedEvent(1L, Instant.now());

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> commit(publisher, event))
                    .expectNext(event)
                    .verifyComplete();
        }

        @Test
        void subscribe_isolatesGameIds() {
            var event1 = new GameStartedEvent(1L, Instant.now());
            var event2 = new GameStartedEvent(2L, Instant.now());

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> commit(publisher, event2, event1))
                    .expectNext(event1)
                    .verifyComplete();
        }

        @Test
        void eventNobodyListenedTo_isNotKeptForTheNextSubscriber() {
            commit(publisher, new GameStartedEvent(1L, Instant.now()));

            assertReceivesOnlyTheNextEvent();
        }

        @Test
        void eventAfterEveryoneLeft_isNotKeptForTheNextSubscriber() {
            Disposable first = publisher.subscribe(1L).subscribe();
            Disposable second = publisher.subscribe(1L).subscribe();
            first.dispose();
            second.dispose();
            commit(publisher, new GameStartedEvent(1L, Instant.now()));

            assertReceivesOnlyTheNextEvent();
        }

        @Test
        void fluxNobodySubscribesTo_keepsNothing() {
            publisher.subscribe(1L);
            commit(publisher, new GameStartedEvent(1L, Instant.now()));

            assertReceivesOnlyTheNextEvent();
        }

        @Test
        void subscriberLeaves_theOtherKeepsReceiving() {
            Disposable leaver = publisher.subscribe(1L).subscribe();
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher.subscribe(1L).subscribe(received::add);

            leaver.dispose();

            var event = new GameStartedEvent(1L, Instant.now());
            commit(publisher, event);
            assertThat(received).containsExactly(event);
        }

        @Test
        void lastSubscriberLeavesWhileANewcomerIsAttaching_theNewcomerKeepsReceiving() {
            Disposable leaver = publisher.subscribe(1L).subscribe();
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher.subscribe(1L).doOnSubscribe(_ -> leaver.dispose()).subscribe(received::add);

            var event = new GameStartedEvent(1L, Instant.now());
            commit(publisher, event);

            assertThat(leaver.isDisposed()).isTrue();
            assertThat(received).containsExactly(event);
        }

        @Test
        void eventWhileTheOnlySubscriberIsAttaching_isReceived() {
            var event = new GameStartedEvent(1L, Instant.now());
            List<GameSubscriptionEvent> received = new ArrayList<>();

            publisher.subscribe(1L).doOnSubscribe(_ -> commit(publisher, event)).subscribe(received::add);

            assertThat(received).containsExactly(event);
        }

        @Test
        void subscriberThatFallsBehind_isEndedWithAnError_andTheOthersMissNothing() {
            GameSubscriptionEvent[] events = IntStream.range(0, 300)
                    .mapToObj(i -> new GameStartedEvent(1L, Instant.ofEpochSecond(i)))
                    .toArray(GameSubscriptionEvent[]::new);
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher.subscribe(1L).subscribe(received::add);

            StepVerifier.create(publisher.subscribe(1L), 0)
                    .expectSubscription()
                    .then(() -> commit(publisher, events))
                    .thenRequest(Long.MAX_VALUE)
                    .expectNext(Arrays.copyOf(events, 256))
                    .expectErrorMatches(Exceptions::isOverflow)
                    .verify(Duration.ofSeconds(5));

            assertThat(received).containsExactly(events);
        }

        @Test
        void subscriberThatFallsBehind_isLoggedOnce_withoutTheGame() {
            GameSubscriptionEvent[] events = IntStream.range(0, 300)
                    .mapToObj(i -> new GameStartedEvent(987654321L, Instant.ofEpochSecond(i)))
                    .toArray(GameSubscriptionEvent[]::new);

            assertThat(warningsDuring(() -> StepVerifier.create(publisher.subscribe(987654321L), 0)
                            .expectSubscription()
                            .then(() -> commit(publisher, events))
                            .thenRequest(Long.MAX_VALUE)
                            .expectNextCount(256)
                            .expectErrorMatches(Exceptions::isOverflow)
                            .verify(Duration.ofSeconds(5))))
                    .singleElement(InstanceOfAssertFactories.STRING)
                    .contains("GameStartedEvent")
                    .doesNotContain("987654321");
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
            var next = new GameEndedEvent(1L, Instant.now());
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher.subscribe(1L).subscribe(received::add);

            commit(publisher, next);

            assertThat(received).containsExactly(next);
        }
    }

    @Nested
    class PublishAfterCommit {
        @BeforeEach
        void setUp() {
            TransactionSynchronizationManager.initSynchronization();
        }

        @AfterEach
        void tearDown() {
            TransactionSynchronizationManager.clearSynchronization();
        }

        @Test
        void firesSpringEventImmediately() {
            var event = new GameStartedEvent(1L, Instant.now());

            publisher.publishAfterCommit(event);

            verify(applicationEventPublisher).publishEvent(event);
        }

        @Test
        void publishResultChanged_firesOneSpringEventAndPushesToTheSinkOnlyAfterCommit() {
            List<TransactionSynchronization> synchronizations = new ArrayList<>();
            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> {
                        publisher.publishResultChanged(1L);
                        synchronizations.addAll(TransactionSynchronizationManager.getSynchronizations());
                        assertThat(synchronizations).hasSize(1);
                        synchronizations.getFirst().afterCommit();
                    })
                    .assertNext(event -> {
                        assertThat(event).isInstanceOf(GameResultChangedEvent.class);
                        assertThat(event.gameId()).isEqualTo(1L);
                        assertThat(event.occurredAt()).isNotNull();
                    })
                    .verifyComplete();

            ArgumentCaptor<GameResultChangedEvent> captor = ArgumentCaptor.forClass(GameResultChangedEvent.class);
            verify(applicationEventPublisher, times(1)).publishEvent(captor.capture());
            assertThat(captor.getValue().gameId()).isEqualTo(1L);
        }

        @Test
        void publishResultChanged_doesNotReachTheSinkWithoutCommit() {
            StepVerifier.create(publisher.subscribe(1L).take(Duration.ofMillis(200)))
                    .then(() -> publisher.publishResultChanged(1L))
                    .expectNextCount(0)
                    .verifyComplete();
        }

        @Test
        void publishAfterCommit_stillPublishesTheApplicationEvent_andPushesAfterCommit() {
            var event = new GameCancelledEvent(1L, 7L, null, 3L, null, Instant.now());
            List<TransactionSynchronization> synchronizations = new ArrayList<>();

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .expectSubscription()
                    .then(() -> {
                        publisher.publishAfterCommit(event);
                        synchronizations.addAll(TransactionSynchronizationManager.getSynchronizations());
                    })
                    .expectNoEvent(Duration.ofMillis(100))
                    .then(() -> synchronizations.forEach(TransactionSynchronization::afterCommit))
                    .expectNext(event)
                    .expectComplete()
                    .verify(Duration.ofSeconds(5));

            assertThat(synchronizations).hasSize(1);
            verify(applicationEventPublisher, times(1)).publishEvent(event);
        }
    }

    @Nested
    class PushAfterCommit {
        @BeforeEach
        void setUp() {
            TransactionSynchronizationManager.initSynchronization();
        }

        @AfterEach
        void tearDown() {
            TransactionSynchronizationManager.clearSynchronization();
        }

        @Test
        void pushGameUpdated_sendsOneEventPerGame_howeverOftenItIsCalled_andNoApplicationEvent() {
            List<GameSubscriptionEvent> received = new ArrayList<>();
            publisher.subscribe(1L).subscribe(received::add);
            publisher.subscribe(2L).subscribe(received::add);
            var roster = new TeamRosterUpdatedEvent(1L, Instant.now(), 5L);

            publisher.pushGameUpdated(1L);
            publisher.pushAfterCommit(roster);
            publisher.pushGameUpdated(1L);
            publisher.pushGameUpdated(2L);
            assertThat(received).isEmpty();
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            assertThat(received)
                    .extracting(GameSubscriptionEvent::gameId, Object::getClass)
                    .containsExactly(
                            tuple(1L, GameUpdatedEvent.class),
                            tuple(1L, TeamRosterUpdatedEvent.class),
                            tuple(2L, GameUpdatedEvent.class));
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void pushStatsChanged_readsTheRowsOnceForEverySubscriber_andNotBeforeTheFirstAsks() {
            AtomicInteger reads = new AtomicInteger();
            PlayerStats row = () -> 7L;
            List<GameStatsChangedEvent> received = new ArrayList<>();
            publisher.subscribe(1L).ofType(GameStatsChangedEvent.class).subscribe(received::add);
            publisher.subscribe(1L).ofType(GameStatsChangedEvent.class).subscribe(received::add);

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
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void pushAfterCommit_pushesOnlyAfterCommit_publishesNoApplicationEvent() {
            var event = new GameCancelledEvent(1L, 7L, null, 3L, null, Instant.now());
            List<TransactionSynchronization> synchronizations = new ArrayList<>();

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .expectSubscription()
                    .then(() -> {
                        publisher.pushAfterCommit(event);
                        synchronizations.addAll(TransactionSynchronizationManager.getSynchronizations());
                    })
                    .expectNoEvent(Duration.ofMillis(100))
                    .then(() -> synchronizations.forEach(TransactionSynchronization::afterCommit))
                    .expectNext(event)
                    .expectComplete()
                    .verify(Duration.ofSeconds(5));

            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void pushAfterCommit_rolledBack_pushesNothing() {
            var event = new GameCancelledEvent(1L, 7L, null, 3L, null, Instant.now());
            List<TransactionSynchronization> synchronizations = new ArrayList<>();

            StepVerifier.create(publisher.subscribe(1L).take(Duration.ofMillis(200)))
                    .then(() -> {
                        publisher.pushAfterCommit(event);
                        synchronizations.addAll(TransactionSynchronizationManager.getSynchronizations());
                        synchronizations.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
                    })
                    .expectNextCount(0)
                    .verifyComplete();

            assertThat(synchronizations).hasSize(1);
        }
    }

    @Nested
    class ConcurrentPublishes {

        @Test
        void twoThreadsPublishingToOneGameAtOnce_subscriberReceivesEveryEvent() throws Exception {
            GameSubscriptionEvent eventA = new GameStartedEvent(GAME_1_ID, Instant.now());
            GameSubscriptionEvent eventB = new GameStartedEvent(GAME_1_ID, Instant.now());
            OverlappingPublishes.assertBothArrive(eventA, eventB, () -> {
                GameEventPublisherImpl publisher =
                        new GameEventPublisherImpl(applicationEventPublisher, gameRepository);
                return new Target<>(publisher.subscribe(GAME_1_ID), event -> commit(publisher, event));
            });
        }
    }
}
