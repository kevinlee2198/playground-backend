package com.wilton.playground.integration;

import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.integration.ArchiveRaceSupport.Caller;
import com.wilton.playground.integration.StatementCounter.Statement;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.Disposable;

class GameRevisionIntegrationTest extends AbstractIntegrationTest {

    private static final String OWNER_SUB = "game-revision-owner";
    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long WAITER_SECONDS = 15;

    @Autowired
    private GameEventPublisher gameEventPublisher;

    @Autowired
    private LeagueMembershipService leagueMembershipService;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private HttpGraphQlTester owner;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        owner = authenticatedTester(OWNER_SUB);
        provisionUser(owner);
    }

    @Test
    void newGame_readsZero_andHasNoRow() {
        String gameId = createPublicBasketballGameAndGetId(owner);

        assertThat(revisionOf(gameId)).isZero();
        assertThat(rowsOf(gameId)).isZero();
    }

    @Test
    void eachSnapshotEvent_raisesTheRevisionByOne_andTheEventsGameCarriesIt() throws InterruptedException {
        String gameId = createPublicBasketballGameAndGetId(owner);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(gameId, pushes);
        try {
            assertPush(pushes, "GameSubscriptionStartedEvent", "SCHEDULED", 0);

            transition("startGame", gameId);
            assertPush(pushes, "GameChangedEvent", "IN_PROGRESS", 1);
            assertThat(revisionOf(gameId)).isEqualTo(1);

            transition("endGame", gameId);
            assertPush(pushes, "GameChangedEvent", "COMPLETE", 2);
            assertThat(revisionOf(gameId)).isEqualTo(2);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void severalEventsAboutOneGameInOneTransaction_raiseTheRevisionOnce() {
        String gameId = createPublicBasketballGameAndGetId(owner);

        tx.executeWithoutResult(_ -> {
            push(gameId);
            push(gameId);
        });

        assertThat(revisionOf(gameId)).isEqualTo(1);
    }

    @Test
    void aMutationsAnswer_carriesTheRevisionOfItsEvent_andOfTheNextRead() throws InterruptedException {
        String gameId = createPublicBasketballGameAndGetId(owner);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(gameId, pushes);
        try {
            assertPush(pushes, "GameSubscriptionStartedEvent", "SCHEDULED", 0);

            assertThat(revisionAnsweredToDescription(gameId, "Bring water")).isEqualTo(1);
            assertPush(pushes, "GameChangedEvent", "SCHEDULED", 1);
            assertThat(revisionOf(gameId)).isEqualTo(1);

            assertThat(revisionAnsweredToDescription(gameId, "Bring two balls")).isEqualTo(2);
            assertPush(pushes, "GameChangedEvent", "SCHEDULED", 2);
            assertThat(revisionOf(gameId)).isEqualTo(2);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void aMutationThatChangesNothing_answersTheRevisionItRead() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        assertThat(revisionAnsweredToDescription(gameId, "Bring water")).isEqualTo(1);

        assertThat(revisionAnsweredToDescription(gameId, "Bring water")).isEqualTo(1);
        assertThat(revisionOf(gameId)).isEqualTo(1);
    }

    @Test
    void aMutationThatWaitedForTheGamesLock_answersTheRevisionOfItsOwnCommit() throws Exception {
        String gameId = createPublicBasketballGameAndGetId(owner);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbc, "game", () -> {
                    gameRepository.findWithLockById(Long.valueOf(gameId)).orElseThrow();
                    push(gameId);
                })) {
            gate.hold();
            Future<Long> answer = pool.submit(() -> revisionAnsweredToDescription(gameId, "Bring water"));
            gate.awaitWaiters(1);
            gate.release();

            assertThat(answer.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo(2);
        }
        assertThat(revisionOf(gameId)).isEqualTo(2);
    }

    @Test
    void aTransactionThatChangesTwoGames_leavesEachLoadedGameWithItsNewRevision() {
        Long first = Long.valueOf(createPublicBasketballGameAndGetId(owner));
        Long second = Long.valueOf(createPublicBasketballGameAndGetId(owner));
        tx.executeWithoutResult(_ -> gameEventPublisher.pushGameChanged(second));

        List<Game> games = tx.execute(_ -> {
            List<Game> loaded = gameRepository.findWithLockByIdInOrderByIdAsc(List.of(first, second));
            loaded.forEach(game -> gameEventPublisher.pushGameChanged(game.getId()));
            return loaded;
        });

        assertThat(games).extracting(Game::getRevision).containsExactly(1L, 2L);
        assertThat(revisionOf(first.toString())).isEqualTo(1);
        assertThat(revisionOf(second.toString())).isEqualTo(2);
    }

    @Test
    void rolledBackTransaction_leavesTheRevision() {
        String gameId = createPublicBasketballGameAndGetId(owner);

        tx.executeWithoutResult(status -> {
            push(gameId);
            status.setRollbackOnly();
        });

        assertThat(revisionOf(gameId)).isZero();
    }

    @Test
    void statsSave_leavesTheRevision() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        Long ownerId = getCurrentUserId(owner);
        addTeam(gameId, ownerId);
        transition("startGame", gameId);
        long before = revisionOf(gameId);

        assertAssistsSaved(saveAssists(owner, ownerId, gameId, 3), 3);

        assertThat(before).isPositive();
        assertThat(revisionOf(gameId)).isEqualTo(before);
    }

    @Test
    void theBumpIsTheLastStatementOfTheTransaction_afterPendingEntityChanges() {
        String first = createPublicBasketballGameAndGetId(owner);
        String second = createPublicBasketballGameAndGetId(owner);

        List<String> statements = StatementCounter.preparedStatements(() -> tx.executeWithoutResult(_ -> {
                    push(second);
                    push(first);
                    gameRepository
                            .findById(Long.valueOf(first))
                            .orElseThrow()
                            .setDescription("changed after the events");
                }))
                .statements()
                .stream()
                .map(Statement::sql)
                .toList();

        assertThat(statements).filteredOn(sql -> sql.startsWith("update game ")).hasSize(1);
        assertThat(statements)
                .filteredOn(sql -> sql.contains("INSERT INTO game_revision"))
                .containsExactly(statements.getLast());
        assertThat(revisionOf(first)).isEqualTo(1);
        assertThat(revisionOf(second)).isEqualTo(1);
    }

    @Test
    void severalGames_areLockedInAscendingIdOrder_whateverTheEventOrder() throws Exception {
        assertLowerGameIsLockedFirst((lower, higher) -> {
            push(higher);
            push(lower);
        });
    }

    @Test
    void raiseRevisions_locksInAscendingIdOrder_whateverTheOrderOfTheIds() throws Exception {
        assertLowerGameIsLockedFirst((lower, higher) ->
                gameRepository.raiseRevisions(new Long[] {Long.valueOf(higher), Long.valueOf(lower)}));
    }

    @Test
    void aChangeOfAGameAndOfALeaguesMembers_locksTheChatRoomBeforeTheRevision() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        LeagueTestFixtures leagues = new LeagueTestFixtures(owner);
        String leagueId = leagues.createLeague(leagues.createOrganization("Order Org"), "Order League", "PUBLIC");
        HttpGraphQlTester member = authenticatedTester("game-revision-member");
        Long memberId = getCurrentUserId(member);
        leagues.addMember(leagueId, member, memberId);
        PlaygroundPrincipal leaver = ArchiveRaceSupport.principal(new Caller(member, memberId, "game-revision-member"));

        List<Statement> statements = StatementCounter.preparedStatements(() -> tx.executeWithoutResult(_ -> {
                    push(gameId);
                    leagueMembershipService.leaveLeague(Long.valueOf(leagueId), leaver);
                }))
                .statements();

        assertThat(statements)
                .extracting(Statement::sql)
                .filteredOn(sql -> sql.contains("FROM chat_room WHERE id = ? FOR NO KEY UPDATE")
                        || sql.contains("INSERT INTO game_revision"))
                .satisfiesExactly(
                        room -> assertThat(room).contains("chat_room"),
                        revision -> assertThat(revision).contains("game_revision"));
    }

    @Test
    void deletingAGameInSql_waitsForAWriterOfItsTeamsBeforeItLocksTheRevision() throws Exception {
        String gameId = createPublicBasketballGameAndGetId(owner);
        addTeam(gameId, getCurrentUserId(owner));
        assertThat(revisionOf(gameId)).isEqualTo(1);

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> delete = tx.execute(_ -> {
                jdbc.queryForList(
                        "SELECT id FROM team_instance WHERE game_id = ? FOR UPDATE", Long.class, Long.valueOf(gameId));
                Future<?> waiting =
                        pool.submit(() -> jdbc.update("DELETE FROM game WHERE id = ?", Long.valueOf(gameId)));
                Awaitility.await()
                        .pollInSameThread()
                        .pollInterval(Duration.ofMillis(20))
                        .atMost(Duration.ofSeconds(WAITER_SECONDS))
                        .until(this::someoneWaitsForThisTransaction);
                push(gameId);
                return waiting;
            });
            delete.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }

        assertThat(rowsOf(gameId)).isZero();
    }

    @Test
    void aStoredRevisionBelowOne_isRefused() {
        String gameId = createPublicBasketballGameAndGetId(owner);

        assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO game_revision (game_id, revision) VALUES (?, 0)", Long.valueOf(gameId)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("game_revision_positive");
    }

    private void assertLowerGameIsLockedFirst(BiConsumer<String, String> raiseBoth) throws Exception {
        String lower = createPublicBasketballGameAndGetId(owner);
        String higher = createPublicBasketballGameAndGetId(owner);
        assertThat(Long.valueOf(lower)).isLessThan(Long.valueOf(higher));
        tx.executeWithoutResult(_ -> {
            push(lower);
            push(higher);
        });

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager, jdbc, "lower game's revision", () -> lockRevision(lower, ""))) {
            gate.hold();
            Future<?> raise = pool.submit(() -> tx.executeWithoutResult(_ -> raiseBoth.accept(lower, higher)));
            gate.awaitWaiterOn("INSERT INTO game_revision");

            tx.executeWithoutResult(_ -> lockRevision(higher, " NOWAIT"));

            gate.release();
            raise.get(WAITER_SECONDS, TimeUnit.SECONDS);
        }
        assertThat(revisionOf(lower)).isEqualTo(2);
        assertThat(revisionOf(higher)).isEqualTo(2);
    }

    @Test
    void deletingAGame_removesItsRow() {
        String gameId = createPublicBasketballGameAndGetId(owner);
        tx.executeWithoutResult(_ -> push(gameId));
        assertThat(rowsOf(gameId)).isEqualTo(1);

        owner.document("mutation { deleteGame(input: { id: %s }) { __typename } }".formatted(gameId))
                .execute()
                .path("deleteGame.__typename")
                .entity(String.class)
                .isEqualTo("DeleteGameResponse");

        assertThat(rowsOf(gameId)).isZero();
    }

    private Disposable subscribe(String gameId, BlockingQueue<GraphQlTester.Response> pushes) {
        return authenticatedWsTester(OWNER_SUB)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) {
                            __typename
                            ... on GameSubscriptionStartedEvent { game { gameStatus revision } }
                            ... on GameChangedEvent { game { gameStatus revision } }
                          }
                        }
                        """.formatted(gameId))
                .executeSubscription()
                .toFlux()
                .subscribe(pushes::add);
    }

    private void push(String gameId) {
        gameEventPublisher.pushGameChanged(Long.valueOf(gameId));
    }

    private boolean someoneWaitsForThisTransaction() {
        return jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM pg_locks"
                        + " WHERE NOT granted AND pg_backend_pid() = ANY (pg_blocking_pids(pid)))",
                Boolean.class);
    }

    private void lockRevision(String gameId, String waitMode) {
        jdbc.queryForObject(
                "SELECT revision FROM game_revision WHERE game_id = ? FOR UPDATE" + waitMode,
                Long.class,
                Long.valueOf(gameId));
    }

    private int rowsOf(String gameId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM game_revision WHERE game_id = ?", Integer.class, Long.valueOf(gameId));
    }

    private long revisionAnsweredToDescription(String gameId, String description) {
        return owner.document("""
                        mutation {
                          updateGame(input: { id: %s, description: "%s" }) {
                            ... on UpdateGameResponse { game { revision } }
                          }
                        }
                        """.formatted(gameId, description))
                .execute()
                .path("updateGame.game.revision")
                .entity(Long.class)
                .get();
    }

    private long revisionOf(String gameId) {
        return owner.document("query { game(id: %s) { revision } }".formatted(gameId))
                .execute()
                .path("game.revision")
                .entity(Long.class)
                .get();
    }

    private void addTeam(String gameId, Long userId) {
        owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            requestId: "%s", gameId: %s, name: "Home", userIds: [%d]
                          } }) {
                            __typename
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId, userId))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
    }

    private void transition(String mutation, String gameId) {
        owner.document("mutation { %s(input: { id: %s }) { __typename } }".formatted(mutation, gameId))
                .execute()
                .errors()
                .verify()
                .path(mutation + ".__typename")
                .entity(String.class)
                .satisfies(typename -> assertThat(typename).endsWith("GameResponse"));
    }

    private static void assertPush(
            BlockingQueue<GraphQlTester.Response> pushes, String typename, String gameStatus, long revision)
            throws InterruptedException {
        GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(push).as("subscription push").isNotNull();
        push.path("gameEvents.__typename")
                .entity(String.class)
                .isEqualTo(typename)
                .path("gameEvents.game.gameStatus")
                .entity(String.class)
                .isEqualTo(gameStatus)
                .path("gameEvents.game.revision")
                .entity(Long.class)
                .isEqualTo(revision);
    }
}
