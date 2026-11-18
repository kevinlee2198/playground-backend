package com.wilton.playground.common.test;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.function.Consumer;
import java.util.function.Supplier;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

/**
 * Forces two publishes to one subscriber to overlap, and asserts the subscriber receives both. Each round holds A's emit
 * open inside the subscriber until B has either returned from {@code publish} or is blocked waiting for A, so the
 * overlap never depends on chance. The publishes run on platform threads, where {@link Thread.State#BLOCKED} is
 * observable.
 */
public final class OverlappingPublishes {
    private static final int ROUNDS = 10;
    private static final Duration WAIT = Duration.ofSeconds(5);

    private OverlappingPublishes() {}

    /** A fresh publisher for one round: the stream its subscriber listens to, and how to publish to it. */
    public record Target<E>(Flux<E> events, Consumer<E> publish) {}

    /**
     * A is told from B by identity, not equals, since some events are records that can be equal; pass two distinct
     * objects.
     */
    public static <E> void assertBothArrive(E eventA, E eventB, Supplier<Target<E>> newTarget) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                int i = round;
                Target<E> target = newTarget.get();
                List<E> received = new CopyOnWriteArrayList<>();
                CountDownLatch aInsideEmit = new CountDownLatch(1);
                AtomicReference<Thread> bThread = new AtomicReference<>();
                AtomicBoolean bReturned = new AtomicBoolean();
                AtomicBoolean holdTimedOut = new AtomicBoolean();

                Disposable sub = target.events().subscribe(event -> {
                    received.add(event);
                    if (event == eventA) {
                        aInsideEmit.countDown();
                        holdTimedOut.set(!awaitReturnedOrBlocked(bReturned, bThread));
                    }
                });
                try {
                    Future<?> a = executor.submit(() -> target.publish().accept(eventA));
                    Future<?> b = executor.submit(() -> {
                        bThread.set(Thread.currentThread());
                        assertThat(aInsideEmit.await(WAIT.toMillis(), TimeUnit.MILLISECONDS))
                                .as("round %d: A reached the subscriber", i)
                                .isTrue();
                        target.publish().accept(eventB);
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
