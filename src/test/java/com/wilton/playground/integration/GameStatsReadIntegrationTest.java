package com.wilton.playground.integration;

import static com.wilton.playground.integration.GameEventFeed.STARTED;
import static com.wilton.playground.integration.GameEventFeed.STATS_CHANGED;
import static com.wilton.playground.integration.StatsTestClient.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.argThat;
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
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Stubber;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.graphql.client.SubscriptionErrorException;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
class GameStatsReadIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String VIEWER_SUB = "gsr-viewer";
    private static final String OUTSIDER_SUB = "gsr-outsider";
    private static final String ROWS =
            "... on GameStatsChangedEvent { stats { basketball { id version assists athlete { id } } } }";
    private static final String ROWS_WITH_THEIR_PERSONS =
            "... on GameStatsChangedEvent { stats { basketball { id version assists " + ATHLETE + " } } }";
    private static final String USER =
            "... on User { id username displayName profilePicture { __typename ... on ImageResource { thumbnailUrl } } }";
    private static final String GAME_FIELDS = """
            {
              id revision gameStatus visibility shareToken description startDate startDay sportType statEntryMode
              canUpdate: can(action: UPDATE)
              canDelete: can(action: DELETE)
              canStart: can(action: START)
              canEnd: can(action: END)
              canFinalizeResults: can(action: FINALIZE_RESULTS)
              canUnfinalizeResults: can(action: UNFINALIZE_RESULTS)
              canManageEditors: can(action: MANAGE_EDITORS)
              canInvite: can(action: INVITE)
              canAddParticipants: can(action: ADD_PARTICIPANTS)
              canEnterStats: can(action: ENTER_STATS)
              canEnterOwnStats: can(action: ENTER_OWN_STATS)
              canAddMedia: can(action: ADD_MEDIA)
              canModerateMedia: can(action: MODERATE_MEDIA)
              canJoin: can(action: JOIN)
              canLeave: can(action: LEAVE)
              metadata { __typename ... on BasketballGameMetadata { format periods } }
              sides {
                __typename id name
                score { __typename ... on PointsScore { points } }
                athletes { id person { name user { %1$s } } }
                canJoin: can(action: JOIN)
              }
              recording { recordedAt recordedBy { %1$s } }
              viewerAthlete { id answer invitedBy { name user { id displayName } } }
              court
              place {
                name
                address { street city state postalCode country }
                coordinates { latitude longitude }
              }
            }
            """.formatted(USER);
    private static final String GAME_PAGE = "... on GameChangedEvent { game " + GAME_FIELDS + " }";
    private static final int STATEMENTS_OF_THE_PAGE_OF_A_LIVE_GAME = 20;
    private static final int POLICY_CALLS_OF_THE_PAGE_OF_A_LIVE_GAME = 3;
    private static final int STATEMENTS_OF_THE_PAGE_OF_AN_ENDED_GAME = 20;
    private static final String MARKER = GameEventFeed.GAME_CHANGED;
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
    private Long viewersPlace;
    private Long membersPlace;

    @BeforeEach
    void startAGame() {
        owner = account("gsr-owner");
        viewer = account(VIEWER_SUB);
        member = account("gsr-member");
        account(OUTSIDER_SUB);
        gameId = startedGame(owner, "basketball", "format: FIVE_ON_FIVE", viewer, member);
        viewersPlace = rosters.placeOf(gameId, viewer.id());
        membersPlace = rosters.placeOf(gameId, member.id());
        saveAssists();
    }

    @Test
    void twelveViewers_whoKnowTheAthletes_costOneReadOfTheRows_andNothingElse() {
        Cost cost = costOfListening(signedInViewers(VIEWERS), ROWS);

        assertThat(cost.rowReads()).as("%s", cost).isEqualTo(1);
        assertThat(cost.statements()).as("%s", cost).isEqualTo(1);
        assertThat(cost.policyCalls()).isZero();
    }

    @Test
    void twelveViewers_whoAskForThePersons_costTwoStatementsMoreEach_andNoPolicyCall() {
        Cost cost = costOfListening(signedInViewers(VIEWERS), ROWS_WITH_THEIR_PERSONS);

        assertThat(cost.rowReads()).as("%s", cost).isEqualTo(1);
        assertThat(cost.statements()).as("%s", cost).isEqualTo(1 + 2 * VIEWERS);
        assertThat(cost.policyCalls()).isZero();
    }

    @Test
    void aVisitor_costsNoBlockQuery() {
        int ofTheRowsAndTheirAccounts = 2;
        int ofWhetherNamesAreShown = 1;

        Cost cost = costOfListening(List.of(unauthenticatedWsTester()), ROWS_WITH_THEIR_PERSONS);

        assertThat(cost.rowReads()).as("%s", cost).isEqualTo(1);
        assertThat(cost.statements()).as("%s", cost).isEqualTo(ofTheRowsAndTheirAccounts + ofWhetherNamesAreShown);
        assertThat(cost.policyCalls()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5})
    void aGameChange_costsEachSignedInViewerTheSame(int viewers) {
        addAwayTeamGuestPlaceAndScore();

        Cost cost = costOfListening(signedInViewers(viewers), GAME_PAGE, this::sendMarker, MARKER);

        assertThat(cost.statements()).as("%s", cost).isEqualTo(STATEMENTS_OF_THE_PAGE_OF_A_LIVE_GAME * viewers);
        assertThat(cost.policyCalls()).isEqualTo(POLICY_CALLS_OF_THE_PAGE_OF_A_LIVE_GAME * viewers);
    }

    @Test
    void aChangeOfAnEndedGame_costsOneMorePolicyCall_forWhoMaySeeItsPlace() {
        addAwayTeamGuestPlaceAndScore();
        assertThat(mutationTypename(owner, "endGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("EndGameResponse");

        Cost cost = costOfListening(signedInViewers(1), GAME_PAGE, this::sendMarker, MARKER);

        assertThat(cost.statements()).as("%s", cost).isEqualTo(STATEMENTS_OF_THE_PAGE_OF_AN_ENDED_GAME);
        assertThat(cost.policyCalls()).isEqualTo(POLICY_CALLS_OF_THE_PAGE_OF_A_LIVE_GAME + 1);
    }

    @Test
    void theGamePage_loadsWhatItsActionsNeedOnce() {
        addAwayTeamGuestPlaceAndScore();
        int ofTheGame = 1;
        int ofTheActions = 1;
        int ofTheSides = 1;
        int ofTheirAthletes = 1;
        int ofTheViewersPlace = 1;
        int ofAResultOutsideALeague = 0;
        clearInvocations(permissionService);
        Statements page = StatementCounter.preparedStatements(() -> authenticatedTester(OUTSIDER_SUB)
                .document("query { game(id: %s) %s }".formatted(gameId, GAME_FIELDS))
                .execute()
                .path("game.sides[*].canJoin")
                .entityList(Boolean.class)
                .hasSize(2));

        assertReadsOf("game_result", ofAResultOutsideALeague, page);
        assertReadsOf(RosterTestFixtures.SIDES, ofTheActions + ofTheSides, page);
        assertReadsOf("game_athlete", ofTheGame + ofTheActions + ofTheirAthletes + ofTheViewersPlace, page);
        assertReadsOf("game_member", ofTheGame + ofTheActions, page);
        assertThat(policyCalls()).isEqualTo(POLICY_CALLS_OF_THE_PAGE_OF_A_LIVE_GAME);
    }

    private static void assertReadsOf(String table, int expected, Statements statements) {
        assertThat(statements.statements().stream()
                        .filter(statement -> statement.sql().contains("from " + table + " ")))
                .as("reads of %s in %s", table, statements)
                .hasSize(expected);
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
    void gameChangedAndStatsSavedWhileTheFirstGameIsRead_bothFollow() throws Exception {
        try (Hold hold = new Hold()) {
            holdTheGameReadOfTheViewer(hold);
            try (GameEventFeed feed = new GameEventFeed(authenticatedWsTester(VIEWER_SUB), gameId, ROWS)) {
                hold.awaitWaiter();
                sendMarker();
                saveAssists();
                hold.release();

                assertThat(feed.next()).containsEntry("__typename", STARTED);
                assertThat(feed.next()).containsEntry("__typename", MARKER);
                assertThat(feed.next()).containsEntry("__typename", STATS_CHANGED);
            }
        }
    }

    @Test
    void whileOneViewersGameIsRead_theChangeAnswers_andTheOthersGetEveryEvent() throws Exception {
        try (Hold hold = new Hold();
                GameEventFeed ofTheViewer = listen(VIEWER_SUB);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB)) {
            holdTheGameReadOfTheViewer(hold);

            sendMarker();
            hold.awaitWaiter();
            saveAssists();

            assertThat(ofTheOutsider.next()).containsEntry("__typename", MARKER);
            assertThat(ofTheOutsider.next()).containsEntry("__typename", STATS_CHANGED);
            hold.release();
            assertThat(ofTheViewer.next()).containsEntry("__typename", MARKER);
            assertThat(ofTheViewer.next()).containsEntry("__typename", STATS_CHANGED);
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
    void viewerThatLeavesDuringTheReadOfTheRows_doesNotInterruptIt() throws Exception {
        assertLeavingDoesNotInterrupt(read -> read.when(gameStatsService).rowsOf(any(), anySet()), this::saveAssists);
    }

    @Test
    void viewerThatLeavesDuringTheReadOfTheGame_doesNotInterruptIt() throws Exception {
        assertLeavingDoesNotInterrupt(this::whenTheGameOfTheViewerIsRead, this::sendMarker);
    }

    private void assertLeavingDoesNotInterrupt(Consumer<Stubber> whenRead, Runnable change) throws Exception {
        CompletableFuture<Boolean> readToItsEnd = new CompletableFuture<>();
        WebSocketGraphQlTester viewers = authenticatedWsTester(VIEWER_SUB);
        try (Hold hold = new Hold();
                GameEventFeed feed = GameEventFeed.listening(viewers, gameId, ROWS)) {
            whenRead.accept(doAnswer(call -> {
                try {
                    hold.waitForRelease();
                    readToItsEnd.complete(true);
                } catch (IllegalStateException e) {
                    readToItsEnd.complete(false);
                    throw e;
                }
                return call.callRealMethod();
            }));

            change.run();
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

    @ParameterizedTest
    @MethodSource("failures")
    void failedGameRead_endsOnlyThatViewersSubscription(
            String classification, RuntimeException failure, CapturedOutput output) {
        try (GameEventFeed ofTheViewer = listen(VIEWER_SUB);
                GameEventFeed ofTheOutsider = listen(OUTSIDER_SUB)) {
            whenTheGameOfTheViewerIsRead(doThrow(failure));

            sendMarker();

            assertThat(classificationOf(ofTheViewer.failure())).isEqualTo(classification);
            assertThat(ofTheOutsider.next()).containsEntry("__typename", MARKER);
        }
        assertThat(output).contains(failure.getClass().getSimpleName()).doesNotContain(SECRET);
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

    private Cost costOfListening(List<WebSocketGraphQlTester> viewers, String selection) {
        return costOfListening(viewers, selection, this::saveAssists, STATS_CHANGED);
    }

    private Cost costOfListening(
            List<WebSocketGraphQlTester> viewers, String selection, Runnable change, String eventType) {
        clearInvocations(permissionService);
        Statements alone = StatementCounter.statementsOnEveryThread(change);
        int policyCallsAlone = policyCalls();

        List<GameEventFeed> feeds = new ArrayList<>();
        try {
            viewers.forEach(subscriber -> feeds.add(GameEventFeed.listening(subscriber, gameId, selection)));
            clearInvocations(permissionService);
            Statements listenedTo = StatementCounter.statementsOnEveryThread(() -> {
                change.run();
                feeds.forEach(feed -> assertThat(feed.next()).containsEntry("__typename", eventType));
            });
            return new Cost(listenedTo, alone, policyCalls() - policyCallsAlone);
        } finally {
            feeds.forEach(GameEventFeed::close);
        }
    }

    private List<WebSocketGraphQlTester> signedInViewers(int count) {
        return IntStream.range(0, count)
                .mapToObj(number -> {
                    account("gsr-viewer-" + number);
                    return authenticatedWsTester("gsr-viewer-" + number);
                })
                .toList();
    }

    private void addAwayTeamGuestPlaceAndScore() {
        assertThat(mutationTypename(owner, RosterMutations.addSide(gameId, "Away", owner.id())))
                .isEqualTo(RosterMutations.SIDE_ADDED);
        Sides sides = sidesOf(gameId);
        assertThat(mutationTypename(owner, RosterMutations.addGuestToTeam(gameId, sides.second(), "Guest")))
                .isEqualTo(RosterMutations.ATHLETE_ADDED);
        assertThat(mutationTypename(owner, """
                        updateGame(input: { id: %s, court: "Court 3", place: { own: {
                          name: "A park", address: { street: "12 Example Street", city: "Test City", postalCode: "12345", country: "US" },
                          coordinates: { latitude: 41.9, longitude: -87.6 }
                        } } })
                        """.formatted(gameId))).isEqualTo("UpdateGameResponse");
        assertThat(mutationTypename(owner, saveGameScore(sides, "{ points: 3 }", "{ points: 1 }")))
                .isEqualTo("SaveGameScoreResponse");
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

    private void holdTheGameReadOfTheViewer(Hold hold) {
        whenTheGameOfTheViewerIsRead(doAnswer(call -> {
            hold.waitForRelease();
            return call.callRealMethod();
        }));
    }

    private void whenTheGameOfTheViewerIsRead(Stubber stubber) {
        stubber.when(permissionService)
                .planResources(
                        argThat(principal ->
                                principal.getId().equals(viewer.id().toString())),
                        any(),
                        any());
    }

    private static String classificationOf(Throwable failure) {
        String classification = GameEventFeed.classificationOf(failure);
        assertThat(((SubscriptionErrorException) failure).getErrors().toString())
                .doesNotContain(SECRET);
        return classification;
    }

    private GameEventFeed listen(String sub) {
        return GameEventFeed.listening(authenticatedWsTester(sub), gameId, ROWS_WITH_THEIR_PERSONS);
    }

    private void sendMarker() {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(_ -> gameEventPublisher.pushGameChanged(Long.valueOf(gameId)));
    }

    private void saveAssists() {
        StatsTestClient.save(
                        owner.tester(),
                        StatsMutation.BASKETBALL,
                        gameId,
                        "id",
                        row(viewersPlace, "assists: 2"),
                        row(membersPlace, "assists: 3"))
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
