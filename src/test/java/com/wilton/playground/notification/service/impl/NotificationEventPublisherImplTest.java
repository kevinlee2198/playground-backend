package com.wilton.playground.notification.service.impl;

import static com.wilton.playground.common.test.TestConstants.USER_1_ID;
import static com.wilton.playground.common.test.TestConstants.principal;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.notification.service.dto.event.NotificationEvent;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;

class NotificationEventPublisherImplTest {

    @Nested
    class ConcurrentPublishes {
        private static final int ROUNDS = 10;
        private static final Duration WAIT = Duration.ofSeconds(5);

        /**
         * Each round holds A's emit open inside the subscriber until B has either returned from {@code publish} or is
         * blocked waiting for A, so the two publishes always overlap.
         */
        @Test
        void twoThreadsPublishingToOneUserAtOnce_subscriberReceivesEveryEvent() throws Exception {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                for (int round = 0; round < ROUNDS; round++) {
                    int i = round;
                    NotificationEventPublisherImpl publisher = new NotificationEventPublisherImpl();
                    NotificationEvent eventA = notificationEvent(1L);
                    NotificationEvent eventB = notificationEvent(2L);
                    List<NotificationEvent> received = new CopyOnWriteArrayList<>();
                    CountDownLatch aInsideEmit = new CountDownLatch(1);
                    AtomicReference<Thread> bThread = new AtomicReference<>();
                    AtomicBoolean bReturned = new AtomicBoolean();
                    AtomicBoolean holdTimedOut = new AtomicBoolean();

                    Disposable sub = publisher.events(principal(USER_1_ID)).subscribe(event -> {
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

        private static NotificationEvent notificationEvent(Long notificationId) {
            NotificationEvent event = new NotificationEvent();
            event.setUserId(USER_1_ID);
            event.setNotificationId(notificationId);
            return event;
        }
    }
}
