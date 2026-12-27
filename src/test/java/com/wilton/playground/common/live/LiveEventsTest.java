package com.wilton.playground.common.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.wilton.playground.common.test.OverlappingPublishes;
import com.wilton.playground.common.test.OverlappingPublishes.Target;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class LiveEventsTest {
    private static final Long KEY = 987654321L;
    private static final Long OTHER_KEY = 2L;
    private static final String FIRST = "first";

    private final LiveEvents<Long, String> liveEvents = new LiveEvents<>();

    private Flux<String> events() {
        return liveEvents.subscribe(KEY, FIRST);
    }

    private static List<String> receivedOf(Flux<String> events) {
        List<String> received = new CopyOnWriteArrayList<>();
        events.subscribe(received::add);
        return received;
    }

    private void assertKeepsNothing() {
        assertThat(liveEvents).extracting("subscribers", MAP).isEmpty();
    }

    @Nested
    class Delivery {
        @Test
        void eachSubscriber_getsItsOwnFirstEvent_thenWhatIsPublished() {
            List<String> one = receivedOf(liveEvents.subscribe(KEY, "one's first"));
            liveEvents.publish(KEY, "a");
            List<String> two = receivedOf(liveEvents.subscribe(KEY, "two's first"));
            liveEvents.publish(KEY, "b");

            assertThat(one).containsExactly("one's first", "a", "b");
            assertThat(two).containsExactly("two's first", "b");
        }

        @Test
        void eventOfAnotherKey_isNotReceived() {
            List<String> received = receivedOf(events());
            List<String> receivedOfTheOther = receivedOf(liveEvents.subscribe(OTHER_KEY, FIRST));

            liveEvents.publish(OTHER_KEY, "a");

            assertThat(received).containsExactly(FIRST);
            assertThat(receivedOfTheOther).containsExactly(FIRST, "a");
        }

        @Test
        void eventForEveryKey_reachesTheSubscribersOfEach() {
            List<String> received = receivedOf(events());
            List<String> receivedOfTheOther = receivedOf(liveEvents.subscribe(OTHER_KEY, FIRST));

            liveEvents.publishToEveryKey(key -> "for " + key);

            assertThat(received).containsExactly(FIRST, "for " + KEY);
            assertThat(receivedOfTheOther).containsExactly(FIRST, "for " + OTHER_KEY);
        }

        @Test
        void unwantedEvents_takeNoPlaceAmongThoseThatWait() {
            StepVerifier.create(liveEvents.subscribe(KEY, FIRST, "wanted"::equals), 0)
                    .expectSubscription()
                    .then(() -> {
                        IntStream.range(0, 300).forEach(_ -> liveEvents.publish(KEY, "unwanted"));
                        liveEvents.publish(KEY, "wanted");
                    })
                    .thenRequest(Long.MAX_VALUE)
                    .expectNext(FIRST, "wanted")
                    .thenCancel()
                    .verify(Duration.ofSeconds(5));
        }

        @Test
        void eventWhileASubscriberIsAttaching_isReceivedAfterTheFirst() {
            List<String> received = receivedOf(events().doOnSubscribe(_ -> liveEvents.publish(KEY, "a")));

            assertThat(received).containsExactly(FIRST, "a");
        }

        @Test
        void whileAnotherThreadKeepsPublishing_everyNewcomerGetsItsFirstEventFirst() throws Exception {
            AtomicBoolean done = new AtomicBoolean();
            try (ExecutorService publisher = Executors.newSingleThreadExecutor()) {
                Future<?> publishing = publisher.submit(() -> {
                    while (!done.get()) {
                        liveEvents.publish(KEY, "a");
                    }
                });
                try {
                    for (int round = 0; round < 50_000; round++) {
                        assertThat(events().blockFirst(Duration.ofSeconds(5)))
                                .as("round %d", round)
                                .isEqualTo(FIRST);
                    }
                } finally {
                    done.set(true);
                }
                publishing.get(5, TimeUnit.SECONDS);
            }
        }

        @Test
        void twoThreadsPublishingAtOnce_subscriberReceivesBoth() throws Exception {
            OverlappingPublishes.assertBothArrive("a", "b", () -> {
                LiveEvents<Long, String> events = new LiveEvents<>();
                return new Target<>(events.subscribe(KEY, FIRST).skip(1), event -> events.publish(KEY, event));
            });
        }
    }

    @Nested
    class NobodyConnected {
        @Test
        void eventAfterEverybodyLeft_isNotKept() {
            Disposable one = events().subscribe();
            Disposable two = events().subscribe();
            one.dispose();
            two.dispose();
            liveEvents.publish(KEY, "missed");

            assertKeepsNothing();
            assertThat(receivedOf(events())).containsExactly(FIRST);
        }

        @Test
        void fluxNobodySubscribesTo_keepsNothing() {
            Flux<String> events = events();
            liveEvents.publish(KEY, "missed");

            assertKeepsNothing();
            assertThat(receivedOf(events)).containsExactly(FIRST);
        }
    }

    @Nested
    class Leaving {
        private static final int ROUNDS = 5_000;

        @Test
        void oneLeaves_theOtherKeepsReceiving() {
            Disposable leaver = events().subscribe();
            List<String> received = receivedOf(events());

            leaver.dispose();
            liveEvents.publish(KEY, "a");

            assertThat(received).containsExactly(FIRST, "a");
        }

        @Test
        void lastOneLeavesAsANewcomerArrives_onOtherThreads_theNewcomerGetsEveryLaterEvent() throws Exception {
            CyclicBarrier together = new CyclicBarrier(3);
            try (ExecutorService threads = Executors.newFixedThreadPool(3)) {
                for (int round = 0; round < ROUNDS; round++) {
                    Disposable leaver = events().subscribe();
                    List<String> received = new CopyOnWriteArrayList<>();
                    Future<?> leaving = threads.submit(() -> {
                        together.await();
                        leaver.dispose();
                        return null;
                    });
                    Future<?> publishing = threads.submit(() -> {
                        together.await();
                        liveEvents.publish(KEY, "meanwhile");
                        return null;
                    });
                    Future<Disposable> arriving = threads.submit(() -> {
                        together.await();
                        return events().subscribe(received::add);
                    });
                    leaving.get(5, TimeUnit.SECONDS);
                    publishing.get(5, TimeUnit.SECONDS);
                    Disposable newcomer = arriving.get(5, TimeUnit.SECONDS);

                    liveEvents.publish(KEY, "later");
                    newcomer.dispose();

                    assertThat(received)
                            .as("round %d", round)
                            .startsWith(FIRST)
                            .endsWith("later")
                            .doesNotHaveDuplicates();
                    assertKeepsNothing();
                }
            }
        }
    }

    @Nested
    class Failing {
        @Test
        void subscriberThatFails_doesNotStopTheOthers() {
            List<String> received = receivedOf(events());
            List<Throwable> failures = new ArrayList<>();
            Flux<String> failing = events().skip(1).doOnNext(_ -> {
                throw new IllegalStateException("broken");
            });
            failing.subscribe(_ -> {}, failures::add);
            failing.subscribe(_ -> {}, failures::add);

            liveEvents.publish(KEY, "a");
            assertThat(failures).hasSize(2).hasOnlyElementsOfType(IllegalStateException.class);

            liveEvents.publish(KEY, "b");
            assertThat(received).containsExactly(FIRST, "a", "b");
        }

        @Test
        void subscriberThatFallsBehind_getsWhatWaited_thenAnError_andTheOthersMissNothing() {
            List<String> received = receivedOf(events());
            List<String> receivedBehind = new ArrayList<>();

            fallBehind(events().doOnNext(receivedBehind::add));

            assertThat(received).hasSize(301).startsWith(FIRST).doesNotHaveDuplicates();
            assertThat(receivedBehind).isEqualTo(received.subList(0, 256));
        }

        @Test
        void subscriberThatFallsBehind_isForgotten_andLoggedOnce_withoutTheKey() {
            assertThat(warningsDuring(() -> fallBehind(events())))
                    .singleElement(InstanceOfAssertFactories.STRING)
                    .contains("String")
                    .doesNotContain(KEY.toString());
            assertKeepsNothing();
        }

        private void fallBehind(Flux<String> events) {
            StepVerifier.create(events, 0)
                    .expectSubscription()
                    .then(() -> IntStream.range(0, 300).forEach(i -> liveEvents.publish(KEY, "event " + i)))
                    .thenRequest(Long.MAX_VALUE)
                    .expectNextCount(256)
                    .expectErrorMatches(Exceptions::isOverflow)
                    .verify(Duration.ofSeconds(5));
        }

        private static List<String> warningsDuring(Runnable action) {
            Logger logger = (Logger) LoggerFactory.getLogger(LiveEvents.class);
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
    }
}
