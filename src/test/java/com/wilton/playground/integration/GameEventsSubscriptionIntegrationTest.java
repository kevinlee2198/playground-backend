package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

class GameEventsSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER_SUB = "game-events-owner";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int ROUNDS = 40;

    @Autowired
    private GameEventPublisher gameEventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private HttpGraphQlTester owner;
    private String gameId;

    @BeforeEach
    void setUp() {
        owner = authenticatedTester(OWNER_SUB);
        provisionUser(owner);
        gameId = createPublicBasketballGameAndGetId(owner);
    }

    @Test
    void startedEventComesFirst_withTheGame() {
        pushGameEnded();

        StepVerifier.create(authenticatedWsTester(OWNER_SUB)
                        .document("""
                                subscription {
                                  gameEvents(gameId: %s) { __typename occurredAt game { id gameStatus revision } }
                                }
                                """.formatted(gameId))
                        .executeSubscription()
                        .toFlux()
                        .take(1))
                .assertNext(response -> response.path("gameEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("GameSubscriptionStartedEvent")
                        .path("gameEvents.occurredAt")
                        .hasValue()
                        .path("gameEvents.game.id")
                        .entity(String.class)
                        .isEqualTo(gameId)
                        .path("gameEvents.game.gameStatus")
                        .entity(String.class)
                        .isEqualTo("SCHEDULED")
                        .path("gameEvents.game.revision")
                        .entity(Long.class)
                        .isEqualTo(1L))
                .expectComplete()
                .verify(TIMEOUT);
    }

    @Test
    void startedEvent_reachesOnlyItsOwnSubscriber_andLeavesTheRevision() {
        List<String> first = new CopyOnWriteArrayList<>();
        List<String> second = new CopyOnWriteArrayList<>();
        Disposable firstSubscription =
                eventTypes(authenticatedWsTester(OWNER_SUB)).subscribe(first::add);
        Awaitility.await().atMost(TIMEOUT).until(() -> first.size() == 1);
        Disposable secondSubscription = eventTypes(unauthenticatedWsTester()).subscribe(second::add);
        try {
            Awaitility.await().atMost(TIMEOUT).until(() -> second.size() == 1);
            assertThat(owner.document("query { game(id: %s) { revision } }".formatted(gameId))
                            .execute()
                            .path("game.revision")
                            .entity(Long.class)
                            .get())
                    .isZero();

            pushGameEnded();

            Awaitility.await().atMost(TIMEOUT).until(() -> first.size() >= 2 && second.size() >= 2);
            assertThat(first).containsExactly("GameSubscriptionStartedEvent", "GameEndedEvent");
            assertThat(second).containsExactly("GameSubscriptionStartedEvent", "GameEndedEvent");
        } finally {
            firstSubscription.dispose();
            secondSubscription.dispose();
        }
    }

    @Test
    void eventPublishedRightAfterTheStartedEvent_isAlwaysReceived() {
        WebSocketGraphQlTester tester = authenticatedWsTester(OWNER_SUB);

        for (int round = 0; round < ROUNDS; round++) {
            assertThat(publishAsSoonAsStarted(tester)).as("round %d", round).isEqualTo("GameEndedEvent");
        }
    }

    @Test
    void newcomerKeepsReceiving_whenTheOnlyOtherSubscriberLeavesWhileItSubscribes() throws InterruptedException {
        WebSocketGraphQlTester newcomer = authenticatedWsTester(OWNER_SUB);
        WebSocketGraphQlTester leaver = unauthenticatedWsTester();

        for (int round = 0; round < ROUNDS; round++) {
            CountDownLatch leaverListens = new CountDownLatch(1);
            Disposable leaving = eventTypes(leaver).subscribe(_ -> leaverListens.countDown());
            assertThat(leaverListens.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS))
                    .isTrue();
            Schedulers.boundedElastic().schedule(leaving::dispose);

            assertThat(publishAsSoonAsStarted(newcomer)).as("round %d", round).isEqualTo("GameEndedEvent");
        }
    }

    private String publishAsSoonAsStarted(WebSocketGraphQlTester tester) {
        return eventTypes(tester)
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(type -> {
                    if (type.equals("GameSubscriptionStartedEvent")) {
                        pushGameEnded();
                    }
                })
                .skip(1)
                .blockFirst(TIMEOUT);
    }

    private Flux<String> eventTypes(WebSocketGraphQlTester tester) {
        return tester.document("subscription { gameEvents(gameId: %s) { __typename } }".formatted(gameId))
                .executeSubscription()
                .toFlux()
                .map(GameEventsSubscriptionIntegrationTest::eventType);
    }

    private static String eventType(GraphQlTester.Response response) {
        return response.path("gameEvents.__typename").entity(String.class).get();
    }

    private void pushGameEnded() {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ ->
                        gameEventPublisher.pushAfterCommit(new GameEndedEvent(Long.valueOf(gameId), Instant.now())));
    }
}
