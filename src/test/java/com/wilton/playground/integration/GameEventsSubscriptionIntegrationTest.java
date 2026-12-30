package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.GAME_CHANGED;
import static com.wilton.playground.integration.GameEventFeed.STARTED;
import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.integration.StatementCounter.Statements;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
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

class GameEventsSubscriptionIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String OWNER_SUB = "game-events-owner";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int ROUNDS = 40;
    private static final int CHANGES_OF_A_WRITER = 20;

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
    void startedEvent_hasTheGameAndItsStats() {
        Account player = account("game-events-player");
        String startedGameId = startedGame(account(OWNER_SUB), "basketball", "format: FIVE_ON_FIVE", player);
        Long place = rosters.placeOf(startedGameId, player.id());
        assertAssistsSaved(saveAssists(owner, place, startedGameId, 3), 3);

        try (GameEventFeed feed = new GameEventFeed(authenticatedWsTester(OWNER_SUB), startedGameId, """
                ... on GameSubscriptionStartedEvent {
                  game { id gameStatus revision stats { basketball { assists } tennis { aces } } }
                }
                """)) {
            Map<String, Object> event = feed.next();

            assertThat(event).containsEntry("__typename", STARTED);
            Map<String, Object> game = map(event.get("game"));
            assertThat(game)
                    .containsEntry("id", startedGameId)
                    .containsEntry("gameStatus", "IN_PROGRESS")
                    .containsEntry("revision", (int) gameRevision(owner, startedGameId));
            assertThat(map(game.get("stats")))
                    .containsEntry("basketball", List.of(Map.of("assists", 3)))
                    .containsEntry("tennis", null);
        }
    }

    @Test
    void everyRevision_isNotLowerThanTheOneBefore() {
        try (GameEventFeed feed = GameEventFeed.listening(
                authenticatedWsTester(OWNER_SUB), gameId, "... on GameChangedEvent { game { revision } }")) {
            Runnable writer = () -> IntStream.range(0, CHANGES_OF_A_WRITER).forEach(_ -> pushGameChange());
            CompletableFuture.allOf(CompletableFuture.runAsync(writer), CompletableFuture.runAsync(writer))
                    .join();

            List<Integer> revisions = IntStream.range(0, 2 * CHANGES_OF_A_WRITER)
                    .mapToObj(_ -> (Integer) map(feed.next().get("game")).get("revision"))
                    .toList();

            assertThat(revisions).isSorted();
            assertThat(revisions.getLast()).isEqualTo(2 * CHANGES_OF_A_WRITER).isEqualTo((int)
                    gameRevision(owner, gameId));
        }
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
            assertThat(gameRevision(owner, gameId)).isZero();

            pushGameChange();

            Awaitility.await().atMost(TIMEOUT).until(() -> first.size() >= 2 && second.size() >= 2);
            assertThat(first).containsExactly(STARTED, GAME_CHANGED);
            assertThat(second).containsExactly(STARTED, GAME_CHANGED);
        } finally {
            firstSubscription.dispose();
            secondSubscription.dispose();
        }
    }

    @Test
    void eventPublishedRightAfterTheStartedEvent_isAlwaysReceived() {
        WebSocketGraphQlTester tester = authenticatedWsTester(OWNER_SUB);

        for (int round = 0; round < ROUNDS; round++) {
            assertThat(publishAsSoonAsStarted(tester)).as("round %d", round).isEqualTo(GAME_CHANGED);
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

            assertThat(publishAsSoonAsStarted(newcomer)).as("round %d", round).isEqualTo(GAME_CHANGED);
        }
    }

    @Test
    void someoneLosesARole_costsReadsForThatPersonAlone_howeverManyListen() {
        Long ownerId = getCurrentUserId(owner);
        List<GameEventFeed> others = new ArrayList<>();
        assertThat(StatementCounter.statementsOnEveryThread(() -> pushRoleLostThenStats(ownerId))
                        .count())
                .isZero();

        try (GameEventFeed feed = GameEventFeed.listening(authenticatedWsTester(OWNER_SUB), gameId, "")) {
            Statements alone = roleLostReachesOnly(feed, ownerId, others);
            IntStream.range(0, 3)
                    .forEach(_ -> others.add(GameEventFeed.listening(unauthenticatedWsTester(), gameId, "")));
            Statements amongOthers = roleLostReachesOnly(feed, ownerId, others);

            assertThat(alone.count()).isPositive();
            assertThat(amongOthers.count()).as("%s", amongOthers).isEqualTo(alone.count());
        } finally {
            others.forEach(GameEventFeed::close);
        }
    }

    private Statements roleLostReachesOnly(GameEventFeed feed, Long userId, List<GameEventFeed> others) {
        return StatementCounter.statementsOnEveryThread(() -> {
            pushRoleLostThenStats(userId);
            assertThat(feed.next()).containsEntry("__typename", GAME_CHANGED);
            assertThat(feed.next()).containsEntry("__typename", STATS_CHANGED);
            others.forEach(other -> assertThat(other.next()).containsEntry("__typename", STATS_CHANGED));
        });
    }

    private void pushRoleLostThenStats(Long userId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(_ -> {
            gameEventPublisher.pushRoleLost(userId);
            gameEventPublisher.pushStatsChanged(Long.valueOf(gameId), StatCategory.BASKETBALL, List::of);
        });
    }

    private String publishAsSoonAsStarted(WebSocketGraphQlTester tester) {
        return eventTypes(tester)
                .publishOn(Schedulers.boundedElastic())
                .doOnNext(type -> {
                    if (type.equals(STARTED)) {
                        pushGameChange();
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

    private void pushGameChange() {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> gameEventPublisher.pushGameChanged(Long.valueOf(gameId)));
    }
}
