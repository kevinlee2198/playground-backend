package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.test.TestConstants.GAME_1_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameResultChangedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import reactor.core.Disposable;
import reactor.test.StepVerifier;

class GameEventPublisherImplTest {

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private GameEventPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        publisher = new GameEventPublisherImpl(applicationEventPublisher);
    }

    @Nested
    class Publish {
        @Test
        void subscribe_receivesPublishedEvents() {
            var event = new GameStartedEvent(1L, Instant.now());

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> publisher.publish(event))
                    .expectNext(event)
                    .verifyComplete();
        }

        @Test
        void subscribe_isolatesGameIds() {
            var event1 = new GameStartedEvent(1L, Instant.now());
            var event2 = new GameStartedEvent(2L, Instant.now());

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .then(() -> {
                        publisher.publish(event2);
                        publisher.publish(event1);
                    })
                    .expectNext(event1)
                    .verifyComplete();
        }

        @Test
        void publish_noSubscribers_doesNotThrow() {
            var event = new GameStartedEvent(1L, Instant.now());
            publisher.publish(event);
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
                        // Nothing reaches the sink before the commit callback runs.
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
        void pushAfterCommit_pushesOnlyAfterCommit_publishesNoApplicationEvent() {
            var event = new GameCancelledEvent(1L, 7L, null, 3L, null, Instant.now());
            List<TransactionSynchronization> synchronizations = new ArrayList<>();

            StepVerifier.create(publisher.subscribe(1L).take(1))
                    .expectSubscription()
                    .then(() -> {
                        publisher.pushAfterCommit(event);
                        synchronizations.addAll(TransactionSynchronizationManager.getSynchronizations());
                    })
                    // Nothing reaches the sink before the commit callback runs.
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
        private static final int ROUNDS = 10;
        private static final Duration WAIT = Duration.ofSeconds(5);

        /**
         * Each round holds A's emit open inside the subscriber until B has either returned from {@code publish} or is
         * blocked waiting for A, so the two publishes always overlap.
         */
        @Test
        void twoThreadsPublishingToOneGameAtOnce_subscriberReceivesEveryEvent() throws Exception {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                for (int round = 0; round < ROUNDS; round++) {
                    int i = round;
                    GameEventPublisherImpl publisher = new GameEventPublisherImpl(applicationEventPublisher);
                    GameSubscriptionEvent eventA = new GameStartedEvent(GAME_1_ID, Instant.now());
                    GameSubscriptionEvent eventB = new GameStartedEvent(GAME_1_ID, Instant.now());
                    List<GameSubscriptionEvent> received = new CopyOnWriteArrayList<>();
                    CountDownLatch aInsideEmit = new CountDownLatch(1);
                    AtomicReference<Thread> bThread = new AtomicReference<>();
                    AtomicBoolean bReturned = new AtomicBoolean();
                    AtomicBoolean holdTimedOut = new AtomicBoolean();

                    // Identity, not equals: the two records can be equal when Instant.now() repeats.
                    Disposable sub = publisher.subscribe(GAME_1_ID).subscribe(event -> {
                        received.add(event);
                        if (event == eventA) {
                            aInsideEmit.countDown();
                            holdTimedOut.set(!awaitReturnedOrBlocked(bReturned, bThread));
                        }
                    });
                    try {
                        Future<?> a = executor.submit(() -> publisher.publish(eventA));
                        Future<?> b = executor.submit(() -> {
                            bThread.set(Thread.currentThread());
                            assertThat(aInsideEmit.await(WAIT.toMillis(), TimeUnit.MILLISECONDS))
                                    .as("round %d: A reached the subscriber", i)
                                    .isTrue();
                            publisher.publish(eventB);
                            bReturned.set(true);
                            return null;
                        });
                        a.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                        b.get(WAIT.toMillis(), TimeUnit.MILLISECONDS);
                    } finally {
                        sub.dispose();
                    }

                    assertThat(holdTimedOut)
                            .as("round %d: B neither returned nor blocked while A was emitting", i)
                            .isFalse();
                    assertThat(received).as("round %d", i).containsExactlyInAnyOrder(eventA, eventB);
                }
            } finally {
                executor.shutdownNow();
            }
        }

        private static boolean awaitReturnedOrBlocked(AtomicBoolean returned, AtomicReference<Thread> thread) {
            long deadline = System.nanoTime() + WAIT.toNanos();
            while (!returned.get() && !isBlocked(thread.get())) {
                if (System.nanoTime() - deadline > 0) {
                    return false;
                }
                Thread.onSpinWait();
            }
            return true;
        }

        private static boolean isBlocked(Thread thread) {
            return thread != null && thread.getState() == Thread.State.BLOCKED;
        }
    }
}
