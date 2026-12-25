package com.wilton.playground.integration;

import static com.wilton.playground.integration.ArchiveRaceSupport.WAITER_SECONDS;
import static com.wilton.playground.integration.ArchiveRaceSupport.withoutWaiting;
import static com.wilton.playground.integration.StatsTestClient.SAVED;
import static com.wilton.playground.integration.StatsTestClient.outcome;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.repository.GameLockSql;
import com.wilton.playground.core.repository.GameRepository;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.graphql.ResponseError;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GameRowLockSemanticsIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final String SINGLE_GAME_LOCK = GameLockSql.SINGLE_GAME;
    private static final ZoneId GROUP_ZONE = ZoneId.of("America/New_York");

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private HttpGraphQlTester owner;
    private Long gameId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        owner = authenticatedTester("grls-owner");
        provisionUser(owner);
        gameId = Long.valueOf(createTennisSinglesGameAndGetId(owner));
    }

    @Test
    void pooledConnections_haveTenSecondLockTimeout() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertThat(jdbc.queryForObject("show lock_timeout", String.class)).isEqualTo("10s");
        }
    }

    /** FOR NO KEY UPDATE is compatible with the FOR KEY SHARE a child INSERT's FK check takes; FOR UPDATE is not. */
    @Test
    void gameLock_allowsConcurrentChildRowInserts() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            tx.executeWithoutResult(s -> {
                jdbc.execute("set local lock_timeout = '500ms'");
                jdbc.update("insert into game_reminder_sent (game_id) values (?)", gameId);
            });

            assertThat(jdbc.queryForObject(
                            "select count(*) from game_reminder_sent where game_id = ?", Long.class, gameId))
                    .isOne();
        }
    }

    /**
     * Asserts SQLSTATE 55P03 (lock_not_available) rather than an exception type: raw {@link JdbcTemplate} uses
     * Spring's {@code SQLExceptionSubclassTranslator}, which leaves 55P03 uncategorized. Application code
     * reaches the database through Hibernate, which maps it to {@link PessimisticLockingFailureException}
     * (see {@link #gameLockWaiter_failsWithPessimisticLockingFailure}).
     */
    @Test
    void gameLock_stillExcludesOtherWriters() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.queryForObject(
                            "select id from game where id = ? for no key update nowait", Long.class, gameId)))
                    .cause()
                    .isInstanceOfSatisfying(
                            SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("55P03"));
        }
    }

    @Test
    void gameLockWaiter_failsWithPessimisticLockingFailure() throws Exception {
        try (GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();

            assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                        jdbc.execute("set local lock_timeout = '200ms'");
                        gameRepository.findWithLockById(gameId);
                    }))
                    .isInstanceOf(PessimisticLockingFailureException.class);
        }
    }

    @Test
    void singlesScoreUpdate_onAStandaloneGame_waitsOnTheGameLock() throws Exception {
        Long participantId = addOwnerAsPlayer(gameId);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();
            Future<String> update = pool.submit(() -> updateSinglesScore(participantId));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(update.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("UpdateGameParticipantResponse");
        }
    }

    @Test
    void singlesScoreUpdate_onAGroupGame_waitsOnTheGameLock() throws Exception {
        Long groupGameId = groupSinglesGameWithTheOwnerPlaying();
        Long participantId = participantId(groupGameId, getCurrentUserId(owner));

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, groupGameId)) {
            gate.hold();
            Future<String> update = pool.submit(() -> updateSinglesScore(participantId));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(update.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("UpdateGameParticipantResponse");
        }
    }

    @Test
    void removeUserFromTeamInstance_unauthorized_forbiddenWithoutWaitingOnAHeldTeamRow() throws Exception {
        HttpGraphQlTester stranger = provisionedTester("grls-stranger");
        Long ownerId = getCurrentUserId(owner);
        Long teamId = basketballTeamWithTheOwner();

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbc,
                        "team",
                        () -> jdbc.queryForObject(
                                "SELECT id FROM team_instance WHERE id = ? FOR UPDATE", Long.class, teamId))) {
            gate.hold();

            String answer = withoutWaiting(
                    pool.submit(() -> removalErrorClassification(stranger, teamId, ownerId)), "the stranger's removal");

            assertThat(answer).isEqualTo("FORBIDDEN");
        }
        assertThat(teamMembers(teamId)).containsExactly(ownerId);
    }

    @Test
    void removeGameParticipant_unauthorized_forbiddenAsToday() {
        HttpGraphQlTester stranger = provisionedTester("grls-stranger");
        Long participantId = addOwnerAsPlayer(gameId);

        GraphQlTester.Response response =
                stranger.document("""
                        mutation {
                          removeGameParticipant(input: { individual: { id: %s } }) { __typename }
                        }
                        """.formatted(participantId)).execute();

        assertThat(firstErrorClassification(response)).isEqualTo("FORBIDDEN");
        response.path("$.data").valueIsNull();
        assertThat(participantId(gameId, getCurrentUserId(owner))).isEqualTo(participantId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"individual", "teamInstance"})
    void removeGameParticipant_missingId_answersNotFound(String kind) {
        owner.document("""
                        mutation {
                          removeGameParticipant(input: { %s: { id: 999999 } }) {
                            __typename
                            ... on RemoveGameParticipantResponse { id }
                            ... on ParticipantNotFoundError { participantId }
                          }
                        }
                        """.formatted(kind))
                .execute()
                .path("removeGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("ParticipantNotFoundError")
                .path("removeGameParticipant.participantId")
                .entity(Long.class)
                .isEqualTo(999_999L);
    }

    @Test
    void removeUserFromTeamInstance_onAStandaloneGame_waitsOnTheGame_withoutHoldingTheTeam() throws Exception {
        Long ownerId = getCurrentUserId(owner);
        Long teamId = basketballTeamWithTheOwner();

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbc, gameOfTeam(teamId))) {
            gate.hold();
            Future<String> removal = pool.submit(() -> typename(
                    owner,
                    "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                            .formatted(teamId, ownerId)));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            tx.executeWithoutResult(s -> jdbc.queryForObject(
                    "SELECT id FROM team_instance WHERE id = ? FOR UPDATE NOWAIT", Long.class, teamId));
            gate.release();

            assertThat(removal.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("RemoveUserFromTeamInstanceResponse");
        }
        assertThat(teamMembers(teamId)).isEmpty();
    }

    @Test
    void deleteIndividualParticipant_onAStandaloneGame_waitsOnTheGameLock() throws Exception {
        Long participantId = addOwnerAsPlayer(gameId);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, gameId)) {
            gate.hold();
            Future<String> removal = pool.submit(() -> typename(
                    owner, "removeGameParticipant(input: { individual: { id: %s } })".formatted(participantId)));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(removal.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("RemoveGameParticipantResponse");
        }
        assertThat(jdbc.queryForObject(
                        "select count(*) from individual_participant where id = ?", Long.class, participantId))
                .isZero();
    }

    @Test
    void deleteTeamInstance_onAStandaloneGame_waitsOnTheGameLock() throws Exception {
        Long teamId = basketballTeamWithTheOwner();

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbc, gameOfTeam(teamId))) {
            gate.hold();
            Future<String> removal = pool.submit(() ->
                    typename(owner, "removeGameParticipant(input: { teamInstance: { id: %s } })".formatted(teamId)));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(removal.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("RemoveGameParticipantResponse");
        }
        assertThat(jdbc.queryForObject("select count(*) from team_instance where id = ?", Long.class, teamId))
                .isZero();
    }

    @Test
    void addUserToTeamInstance_onAStandaloneGame_waitsOnTheGameLock() throws Exception {
        Long ownerId = getCurrentUserId(owner);
        Long teamId = basketballTeam();

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbc, gameOfTeam(teamId))) {
            gate.hold();
            Future<String> add = pool.submit(() -> typename(
                    owner,
                    "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })".formatted(teamId, ownerId)));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(add.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("AddUserToTeamInstanceResponse");
        }
        assertThat(teamMembers(teamId)).containsExactly(ownerId);
    }

    @Test
    void unauthorizedRemoval_doesNotWaitOnAHeldGame() throws Exception {
        HttpGraphQlTester stranger = provisionedTester("grls-stranger");
        Long ownerId = getCurrentUserId(owner);
        Long teamId = basketballTeamWithTheOwner();

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbc, gameOfTeam(teamId))) {
            gate.hold();

            String answer = withoutWaiting(
                    pool.submit(() -> removalErrorClassification(stranger, teamId, ownerId)), "the stranger's removal");

            assertThat(answer).isEqualTo("FORBIDDEN");
        }
        assertThat(teamMembers(teamId)).containsExactly(ownerId);
    }

    @Test
    void removeGameParticipant_onAGroupGame_waitsOnTheGameLock() throws Exception {
        Long groupGameId = groupSinglesGameWithTheOwnerPlaying();
        Long participantId = participantId(groupGameId, getCurrentUserId(owner));

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, groupGameId)) {
            gate.hold();
            Future<String> removal = pool.submit(() -> typename(
                    owner, "removeGameParticipant(input: { individual: { id: %s } })".formatted(participantId)));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(removal.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("RemoveGameParticipantResponse");
        }
    }

    @Test
    void deleteGame_andAMemberRemoval_onOneStandaloneGame_bothFinish() throws Exception {
        Long ownerId = getCurrentUserId(owner);
        Long teamId = basketballTeamWithTheOwner();
        Long teamGameId = gameOfTeam(teamId);

        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, teamGameId)) {
            gate.hold();
            Future<String> removal = pool.submit(() -> typename(
                    owner,
                    "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                            .formatted(teamId, ownerId)));
            Future<String> deletion =
                    pool.submit(() -> typename(owner, "deleteGame(input: { id: %s })".formatted(teamGameId)));
            gate.awaitWaitersOn(SINGLE_GAME_LOCK, 2);
            gate.release();

            assertThat(removal.get(WAITER_SECONDS, TimeUnit.SECONDS))
                    .isIn("RemoveUserFromTeamInstanceResponse", "TeamInstanceNotFoundError");
            assertThat(deletion.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("DeleteGameResponse");
        }
        assertThat(jdbc.queryForObject("select count(*) from game where id = ?", Long.class, teamGameId))
                .isZero();
    }

    @Test
    void statsSave_waitsOnAHeldGameLock() throws Exception {
        Account logger = account("grls-logger");
        Long loggedId = basketballGameLoggedBy(logger);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = new GameRowLockGate(transactionManager, gameRepository, jdbc, loggedId)) {
            gate.hold();
            Future<String> save = pool.submit(() -> saveBasketballStats(logger, loggedId));
            gate.awaitWaiterOn(GameLockSql.GAMES_SHARE_IN_ID_ORDER);
            gate.release();

            assertThat(save.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo(SAVED);
        }
    }

    @Test
    void statsSave_afterAConcurrentRosterRemovalCommits_isRefused_noRow() throws Exception {
        Account logger = account("grls-logger");
        Long loggedId = basketballGameLoggedBy(logger);
        Long teamA = jdbc.queryForObject(
                "select m.team_instance_id from team_instance_members m"
                        + " join team_instance t on t.id = m.team_instance_id"
                        + " where t.game_id = ? and m.user_id = ?",
                Long.class,
                loggedId,
                logger.id());

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbc, "removal", () -> {
                    gameRepository.findWithLockById(loggedId);
                    jdbc.update(
                            "DELETE FROM team_instance_members WHERE team_instance_id = ? AND user_id = ?",
                            teamA,
                            logger.id());
                })) {
            gate.hold();
            Future<String> save = pool.submit(() -> saveBasketballStats(logger, loggedId));
            gate.awaitWaiterOn(GameLockSql.GAMES_SHARE_IN_ID_ORDER);
            gate.release();

            assertThat(save.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("InputViolationsError");
        }
        assertThat(jdbc.queryForObject(
                        "select count(*) from basketball_stats where user_id = ? and game_id = ?",
                        Long.class,
                        logger.id(),
                        loggedId))
                .isZero();
    }

    @Test
    void twoStatsSaves_onOneGame_doNotWaitOnEachOther() throws Exception {
        Account logger = account("grls-logger");
        Long loggedId = basketballGameLoggedBy(logger);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(
                        transactionManager,
                        jdbc,
                        "share",
                        () -> jdbc.queryForObject(
                                "SELECT id FROM game WHERE id = ? FOR SHARE", Long.class, loggedId))) {
            gate.hold();

            String answer = withoutWaiting(pool.submit(() -> saveBasketballStats(logger, loggedId)), "the stats save");

            assertThat(answer).isEqualTo(SAVED);
        }
    }

    @Test
    void removal_waitsForAStatsSaveHoldingTheShareLock_thenDeletesTheRowItInserted() throws Exception {
        Account logger = account("grls-logger");
        Long loggedId = basketballGameLoggedBy(logger);
        Long teamA = teamOf(loggedId, logger);

        try (ExecutorService pool = Executors.newSingleThreadExecutor();
                GameRowLockGate gate = GameRowLockGate.holding(transactionManager, jdbc, "save", () -> {
                    jdbc.queryForObject("SELECT id FROM game WHERE id = ? FOR SHARE", Long.class, loggedId);
                    jdbc.update("INSERT INTO basketball_stats (game_id, user_id) VALUES (?, ?)", loggedId, logger.id());
                })) {
            gate.hold();
            Future<String> removal = pool.submit(() -> typename(
                    logger.tester(),
                    "removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                            .formatted(teamA, logger.id())));
            gate.awaitWaiterOn(SINGLE_GAME_LOCK);
            gate.release();

            assertThat(removal.get(WAITER_SECONDS, TimeUnit.SECONDS)).isEqualTo("RemoveUserFromTeamInstanceResponse");
        }
        assertThat(jdbc.queryForObject(
                        "select count(*) from basketball_stats where user_id = ? and game_id = ?",
                        Long.class,
                        logger.id(),
                        loggedId))
                .isZero();
    }

    private Long teamOf(Long loggedId, Account player) {
        return jdbc.queryForObject(
                "select m.team_instance_id from team_instance_members m"
                        + " join team_instance t on t.id = m.team_instance_id"
                        + " where t.game_id = ? and m.user_id = ?",
                Long.class,
                loggedId,
                player.id());
    }

    private Long basketballGameLoggedBy(Account logger) {
        return Long.valueOf(logBasketball(logger, me(), guest("Ann"), false));
    }

    private static String saveBasketballStats(Account player, Long savedGameId) {
        return outcome(saveAssists(player.tester(), player.id(), savedGameId.toString(), 2));
    }

    private static String removalErrorClassification(HttpGraphQlTester tester, Long teamId, Long userId) {
        return firstErrorClassification(
                tester.document("""
                        mutation {
                          removeUserFromTeamInstance(input: { teamInstanceId: %s, userId: %s }) {
                            __typename
                          }
                        }
                        """.formatted(teamId, userId)).execute());
    }

    private static String typename(HttpGraphQlTester tester, String call) {
        String field = call.substring(0, call.indexOf('('));
        return tester.document("mutation { " + call + " { __typename } }")
                .execute()
                .path(field + ".__typename")
                .entity(String.class)
                .get();
    }

    private Long gameOfTeam(Long teamId) {
        return jdbc.queryForObject("select game_id from team_instance where id = ?", Long.class, teamId);
    }

    private List<Long> teamMembers(Long teamId) {
        return jdbc.queryForList(
                "select user_id from team_instance_members where team_instance_id = ?", Long.class, teamId);
    }

    private HttpGraphQlTester provisionedTester(String sub) {
        HttpGraphQlTester tester = authenticatedTester(sub);
        provisionUser(tester);
        return tester;
    }

    private static String firstErrorClassification(GraphQlTester.Response response) {
        List<ResponseError> errors = new ArrayList<>();
        response.errors().satisfy(errors::addAll);
        return errors.isEmpty()
                ? null
                : String.valueOf(errors.getFirst().getExtensions().get("classification"));
    }

    private Long basketballTeamWithTheOwner() {
        Long teamId = basketballTeam();
        assertThat(typename(
                        owner,
                        "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                .formatted(teamId, getCurrentUserId(owner))))
                .isEqualTo("AddUserToTeamInstanceResponse");
        return teamId;
    }

    private Long basketballTeam() {
        String basketballGameId = owner.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: FIVE_ON_FIVE },
                            visibility: PUBLIC
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
        return Long.valueOf(owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Team" } }) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), basketballGameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get());
    }

    private Long addOwnerAsPlayer(Long singlesGameId) {
        Long ownerId = getCurrentUserId(owner);
        owner.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) { __typename }
                        }
                        """.formatted(singlesGameId, ownerId))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
        return participantId(singlesGameId, ownerId);
    }

    private Long participantId(Long participantGameId, Long userId) {
        return jdbc.queryForObject(
                "select id from individual_participant where game_id = ? and user_id = ?",
                Long.class,
                participantGameId,
                userId);
    }

    private Long groupSinglesGameWithTheOwnerPlaying() {
        GroupTestFixtures groups = new GroupTestFixtures(owner);
        String groupId = groups.createGroup("Lock Group");
        Long seriesId = Long.parseLong(groups.createSinglesSeries(groupId));
        LocalDate occurrence = jdbc.queryForObject(
                        "select dtstart from game_series where id = ?", Timestamp.class, seriesId)
                .toInstant()
                .atZone(GROUP_ZONE)
                .toLocalDate();
        owner.document("""
                        mutation {
                          upsertOccurrenceRsvp(input: { seriesId: "%d", occurrenceDate: "%s", answer: YES }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, occurrence))
                .execute()
                .path("upsertOccurrenceRsvp.__typename")
                .entity(String.class)
                .isEqualTo("UpsertOccurrenceRsvpResponse");
        owner.document("""
                        mutation {
                          createGameFromSeriesOccurrence(input: { seriesId: "%d", occurrenceDate: "%s" }) {
                            __typename
                          }
                        }
                        """.formatted(seriesId, occurrence))
                .execute()
                .path("createGameFromSeriesOccurrence.__typename")
                .entity(String.class)
                .isEqualTo("CreateGameFromSeriesOccurrenceResponse");
        return jdbc.queryForObject(
                "select id from game where source_series_id = ? and source_occurrence_date = ?",
                Long.class,
                seriesId,
                occurrence);
    }

    private String updateSinglesScore(Long participantId) {
        return owner.document("""
                        mutation {
                          updateGameParticipant(input: { individual: {
                            id: %s
                            metadata: { tennis: { setsWon: 1, sets: [{ gamesWon: 6 }] } }
                          } }) { __typename }
                        }
                        """.formatted(participantId))
                .execute()
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .get();
    }
}
