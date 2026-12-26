package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
import static com.wilton.playground.integration.StatsTestClient.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.integration.StatementCounter.Statements;
import com.wilton.playground.statistic.service.GameStatsService;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.client.SubscriptionErrorException;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
class GameStatsReadIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VIEWER_SUB = "gsr-viewer";
    private static final String OUTSIDER_SUB = "gsr-outsider";
    private static final String ROWS = "... on GameStatsChangedEvent { stats { basketball { id version assists"
            + " user { __typename ... on User { id } } } } }";
    private static final String MARKER = "GameUpdatedEvent";
    private static final String SECRET = "987654321987";
    private static final int VIEWERS = 12;
    private static final int MARKERS = 10;
    private static final int MORE_THAN_THE_BUFFER = 300;

    @MockitoSpyBean
    private PermissionService permissionService;

    @MockitoSpyBean
    private BlockedUserContext.Factory blockedUserContextFactory;

    @MockitoSpyBean
    private GameStatsService gameStatsService;

    @Autowired
    private GameEventPublisher gameEventPublisher;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Account owner;
    private Account viewer;
    private Account member;
    private String gameId;

    @BeforeEach
    void startAGame() {
        owner = account("gsr-owner");
        viewer = account(VIEWER_SUB);
        member = account("gsr-member");
        account(OUTSIDER_SUB);
        gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE", viewer, member);
        saveAssists();
    }

    @Test
    void twelveViewers_costOneReadOfTheRows_andTwoStatementsEach_andNoPolicyCall() {
        List<WebSocketGraphQlTester> viewers = IntStream.range(0, VIEWERS)
                .mapToObj(number -> {
                    account("gsr-viewer-" + number);
                    return authenticatedWsTester("gsr-viewer-" + number);
                })
                .toList();

        Cost cost = costOfListening(viewers);

        assertThat(cost.rowReads()).as("%s", cost).isEqualTo(1);
        assertThat(cost.statements()).as("%s", cost).isEqualTo(1 + 2 * VIEWERS);
        assertThat(cost.policyCalls()).isZero();
    }

    @Test
    void aVisitor_costsNoBlockQuery() {
        Cost cost = costOfListening(List.of(unauthenticatedWsTester()));

        assertThat(cost.rowReads()).as("%s", cost).isEqualTo(1);
        assertThat(cost.statements()).as("%s", cost).isEqualTo(2);
        assertThat(cost.policyCalls()).isZero();
    }

    @Test
    void aSaveCostsItsSaverTheSame_howeverManyListen() {
        Statements withoutListeners = StatementCounter.preparedStatements(this::saveAssists);

        try (GameEventFeed ofTheViewer = listen(VIEWER_SUB);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB)) {
            Statements withListeners = StatementCounter.preparedStatements(() -> {
                saveAssists();
                ofTheViewer.next();
                ofTheOutsider.next();
            });

            assertThat(withListeners.count()).as("%s", withListeners).isEqualTo(withoutListeners.count());
        }
    }

    @Test
    void whileOneViewerIsHeld_theSaveAnswers_andTheOthersGetEveryEvent() throws Exception {
        try (Hold hold = new Hold();
                GameEventFeed ofTheViewer = listen(VIEWER_SUB);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB)) {
            holdTheViewer(hold);

            saveAssists();
            hold.awaitWaiter();
            sendMarker();

            assertThat(ofTheOutsider.next()).containsEntry("__typename", STATS_CHANGED);
            assertThat(ofTheOutsider.next()).containsEntry("__typename", MARKER);
            hold.release();
            assertThat(ofTheViewer.next()).containsEntry("__typename", STATS_CHANGED);
            assertThat(ofTheViewer.next()).containsEntry("__typename", MARKER);
        }
    }

    @Test
    void eventWhoseRowsAreReadSlowly_staysAheadOfTheOnesAfterIt() throws Exception {
        try (Hold hold = new Hold();
                GameEventFeed feed = listen(VIEWER_SUB)) {
            doAnswer(call -> {
                        hold.waitForRelease();
                        return call.callRealMethod();
                    })
                    .when(gameStatsService)
                    .rowsOf(any(), anySet());

            saveAssists();
            hold.awaitWaiter();
            for (int event = 0; event < MARKERS; event++) {
                sendMarker();
            }
            hold.release();

            assertThat(feed.next()).containsEntry("__typename", STATS_CHANGED);
            for (int event = 0; event < MARKERS; event++) {
                assertThat(feed.next()).containsEntry("__typename", MARKER);
            }
        }
    }

    @Test
    void viewerThatFallsBehind_isEndedWithAnError_andTheOthersMissNothing() throws Exception {
        try (Hold hold = new Hold();
                GameEventFeed ofTheViewer = listen(VIEWER_SUB);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB)) {
            holdTheViewer(hold);

            saveAssists();
            hold.awaitWaiter();
            assertThat(ofTheOutsider.next()).containsEntry("__typename", STATS_CHANGED);
            for (int event = 0; event < MORE_THAN_THE_BUFFER; event++) {
                sendMarker();
                assertThat(ofTheOutsider.next()).containsEntry("__typename", MARKER);
            }
            hold.release();

            assertThat(classificationOf(ofTheViewer.failureAfterEvents())).isEqualTo("INTERNAL_ERROR");
        }
    }

    @Test
    void viewerThatLeavesDuringTheRead_doesNotInterruptIt() throws Exception {
        CompletableFuture<Boolean> readToItsEnd = new CompletableFuture<>();
        WebSocketGraphQlTester viewers = authenticatedWsTester(VIEWER_SUB);
        try (Hold hold = new Hold();
                GameEventFeed feed = GameEventFeed.listening(viewers, gameId, ROWS)) {
            doAnswer(call -> {
                        try {
                            hold.waitForRelease();
                            readToItsEnd.complete(true);
                        } catch (IllegalStateException e) {
                            readToItsEnd.complete(false);
                            throw e;
                        }
                        return call.callRealMethod();
                    })
                    .when(gameStatsService)
                    .rowsOf(any(), anySet());

            saveAssists();
            hold.awaitWaiter();
            feed.close();
            viewers.document("query { __typename }")
                    .execute()
                    .path("__typename")
                    .hasValue();
        }

        assertThat(readToItsEnd.get(Hold.SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(
                        "UNAVAILABLE",
                        new DataAccessResourceFailureException(SECRET, new SQLTransientConnectionException(SECRET))),
                Arguments.of("INTERNAL_ERROR", new IllegalStateException(SECRET)));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void failedRead_endsTheSubscriptionsWithAnError_andTheNextOneWorks(
            String classification, RuntimeException failure, CapturedOutput output) {
        try (GameEventFeed ofTheViewer = listen(VIEWER_SUB);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB)) {
            doThrow(failure).when(gameStatsService).rowsOf(any(), anySet());

            saveAssists();

            assertThat(classificationOf(ofTheViewer.failure())).isEqualTo(classification);
            assertThat(classificationOf(ofTheOutsider.failure())).isEqualTo(classification);
        }
        assertThat(output).contains(failure.getClass().getSimpleName()).doesNotContain(SECRET);

        doCallRealMethod().when(gameStatsService).rowsOf(any(), anySet());
        try (GameEventFeed next = listen(VIEWER_SUB)) {
            saveAssists();
            assertThat(next.next()).containsEntry("__typename", STATS_CHANGED);
        }
    }

    private record Cost(Statements listenedTo, Statements alone, long policyCalls) {

        long statements() {
            return listenedTo.count() - alone.count();
        }

        long rowReads() {
            return readsOfRows(listenedTo) - readsOfRows(alone);
        }

        private static long readsOfRows(Statements statements) {
            return statements.statements().stream()
                    .filter(statement -> statement.sql().contains("from basketball_stats"))
                    .count();
        }
    }

    private Cost costOfListening(List<WebSocketGraphQlTester> viewers) {
        clearInvocations(permissionService);
        Statements alone = StatementCounter.statementsOnEveryThread(this::saveAssists);
        int policyCallsAlone = policyCalls();

        List<GameEventFeed> feeds = new ArrayList<>();
        try {
            viewers.forEach(subscriber -> feeds.add(GameEventFeed.listening(subscriber, gameId, ROWS)));
            clearInvocations(permissionService);
            Statements listenedTo = StatementCounter.statementsOnEveryThread(() -> {
                saveAssists();
                feeds.forEach(feed -> assertThat(feed.next()).containsEntry("__typename", STATS_CHANGED));
            });
            return new Cost(listenedTo, alone, policyCalls() - policyCallsAlone);
        } finally {
            feeds.forEach(GameEventFeed::close);
        }
    }

    private int policyCalls() {
        return mockingDetails(permissionService).getInvocations().size();
    }

    private void holdTheViewer(Hold hold) {
        doAnswer(call -> {
                    hold.waitForRelease();
                    return call.callRealMethod();
                })
                .when(blockedUserContextFactory)
                .create(viewer.id());
    }

    private static String classificationOf(Throwable failure) {
        assertThat(failure).isInstanceOf(SubscriptionErrorException.class);
        List<ResponseError> errors = ((SubscriptionErrorException) failure).getErrors();
        assertThat(errors).hasSize(1);
        assertThat(errors.toString()).doesNotContain(SECRET);
        return (String) errors.getFirst().getExtensions().get("classification");
    }

    private GameEventFeed listen(String sub) {
        return GameEventFeed.listening(authenticatedWsTester(sub), gameId, ROWS);
    }

    private void sendMarker() {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> gameEventPublisher.pushGameUpdated(Long.valueOf(gameId)));
    }

    private void saveAssists() {
        StatsTestClient.save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        row(viewer.id(), "assists: 2"),
                        row(member.id(), "assists: 3"))
                .path("saveBasketballStats.stats")
                .entityList(Object.class)
                .hasSize(2);
    }

    private static final class Hold implements AutoCloseable {

        private static final long SECONDS = 60;

        private final CountDownLatch waiting = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);

        void waitForRelease() {
            waiting.countDown();
            try {
                if (!released.await(SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("nobody released the hold");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }

        void awaitWaiter() throws InterruptedException {
            assertThat(waiting.await(SECONDS, TimeUnit.SECONDS))
                    .as("the viewer is held")
                    .isTrue();
        }

        void release() {
            released.countDown();
        }

        @Override
        public void close() {
            release();
        }
    }
}
