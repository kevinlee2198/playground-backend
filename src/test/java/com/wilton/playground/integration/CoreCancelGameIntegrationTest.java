package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.test.StepVerifier;

/**
 * Core {@code cancelGame} end to end against the real Cerbos policies: who may cancel (owner, group
 * admin, league admin), authorize-before-reveal on unreadable games, the {@code GameCancelledEvent}
 * push on {@code gameEvents}, the league-only cancellation notification, and the game-row lock that
 * keeps a concurrent {@code updateGame} from reverting the status.
 */
class CoreCancelGameIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(10);

    /** Time for the WebSocket handshake, connection_init and subscription registration to complete. */
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static final String OWNER_SUB = "ccg-owner";

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester stranger;

    @BeforeEach
    void setUpUsers() {
        owner = provisionedTester(OWNER_SUB);
        stranger = provisionedTester("ccg-stranger");
    }

    @Test
    void owner_cancelsCasualGame() {
        String gameId = createTennisGame(owner, "PUBLIC");

        cancel(owner, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse")
                .path("cancelGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    @Test
    void editor_cancelsCasualGame() {
        HttpGraphQlTester editor = provisionedTester("ccg-editor");
        String gameId = createTennisGame(owner, "PUBLIC");
        owner.document("""
                        mutation { addGameEditor(input: { gameId: %s, userId: %d }) { __typename } }
                        """.formatted(gameId, getCurrentUserId(editor)))
                .execute()
                .path("addGameEditor.__typename")
                .entity(String.class)
                .isEqualTo("AddGameEditorResponse");

        cancel(editor, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse")
                .path("cancelGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    @Test
    void groupAdmin_cancelsOccurrenceGame() {
        HttpGraphQlTester groupAdmin = provisionedTester("ccg-group-admin");
        HttpGraphQlTester member = provisionedTester("ccg-group-member");
        String groupId = createGroup(groupAdmin);
        addGroupMember(groupAdmin, groupId, getCurrentUserId(member));
        String seriesId = createSeries(groupAdmin, groupId);
        // The member materializes, so the member (not the admin) owns the PRIVATE group game.
        String gameId = materializeToday(member, seriesId);

        cancel(groupAdmin, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse")
                .path("cancelGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");
    }

    @Test
    void leagueAdmin_cancelsLeagueGame_andRostersGetGameCancelledNotification() {
        HttpGraphQlTester scheduler = provisionedTester("ccg-league-scheduler");
        HttpGraphQlTester orgAdmin = provisionedTester("ccg-org-admin");
        HttpGraphQlTester rosterMember = provisionedTester("ccg-roster-member");
        Long rosterMemberId = getCurrentUserId(rosterMember);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(scheduler);
        String orgId = fixtures.createOrganization("Metro");
        String leagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        fixtures.addMember(leagueId, rosterMember, rosterMemberId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, rosterMemberId), null);
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");

        // The org admin neither scheduled the game nor holds a league membership.
        cancel(orgAdmin, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse")
                .path("cancelGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");

        awaitEventPublicationsCompleted();
        List<Map<String, Object>> cancelled = notificationsOfType(rosterMember, "GameCancelledNotification");
        assertThat(cancelled).hasSize(1);
        assertThat(cancelled.getFirst().get("game")).isEqualTo(Map.of("id", gameId));
    }

    @Test
    void inProgressGame_returnsInvalidGameStatusTransition() {
        String gameId = createTennisGame(owner, "PUBLIC");
        owner.document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");

        cancel(owner, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidGameStatusTransitionError")
                .path("cancelGame.currentStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    @Test
    void stranger_onReadablePublicGame_getsInsufficientGameRoleError() {
        String gameId = createTennisGame(owner, "PUBLIC");

        cancel(stranger, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGameRoleError")
                .path("cancelGame.gameId")
                .entity(String.class)
                .isEqualTo(gameId);
        assertThat(gameStatus(gameId)).isEqualTo("SCHEDULED");
    }

    @Test
    void stranger_onPrivateGame_getsSameGameNotFoundErrorAsNonexistentId() {
        String privateId = createTennisGame(owner, "PRIVATE");
        String missingId = String.valueOf(Long.MAX_VALUE);

        Map<String, Object> forPrivate = cancelPayload(stranger, privateId);
        Map<String, Object> forMissing = cancelPayload(stranger, missingId);

        assertThat(forPrivate).containsEntry("__typename", "GameNotFoundError").containsEntry("gameId", privateId);
        assertThat(forMissing).containsEntry("gameId", missingId);
        assertThat(withoutId(forPrivate, privateId)).isEqualTo(withoutId(forMissing, missingId));
        assertThat(gameStatus(privateId)).isEqualTo("SCHEDULED");
    }

    /**
     * Over HTTP the filter chain gives an anonymous caller an {@code AnonymousAuthenticationToken}, so
     * {@code @PreAuthorize} raises {@code AccessDeniedException}, which {@code GraphQLExceptionAdvice}
     * classifies FORBIDDEN for every mutation (UNAUTHORIZED is only reached without that token, as in
     * {@code GameControllerGraphQlTest}).
     */
    @Test
    void anonymous_isRejectedWithTopLevelError() {
        String gameId = createTennisGame(owner, "PUBLIC");

        cancel(graphQlTester, gameId)
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")))
                .verify()
                .path("cancelGame")
                .pathDoesNotExist();
        assertThat(gameStatus(gameId)).isEqualTo("SCHEDULED");
    }

    @Test
    void gameEventsSubscriber_receivesGameCancelledEvent() throws InterruptedException {
        String gameId = createTennisGame(owner, "PUBLIC");
        StepVerifier verifier = StepVerifier.create(authenticatedWsTester(OWNER_SUB)
                        .document("""
                                subscription {
                                  gameEvents(gameId: %s) { __typename occurredAt game { gameStatus } }
                                }
                                """.formatted(gameId))
                        .executeSubscription()
                        .toFlux())
                .assertNext(response -> response.path("gameEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("GameCancelledEvent")
                        .path("gameEvents.occurredAt")
                        .hasValue()
                        .path("gameEvents.game.gameStatus")
                        .entity(String.class)
                        .isEqualTo("CANCELLED"))
                .thenCancel()
                .verifyLater();

        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        cancel(owner, gameId).path("cancelGame.__typename").entity(String.class).isEqualTo("CancelGameResponse");

        verifier.verify(VERIFY_TIMEOUT);
    }

    /** O9: the cancellation notification is league-only; a casual game's players are not notified. */
    @Test
    void casualGameCancel_sendsNoLeagueNotification() {
        HttpGraphQlTester player = provisionedTester("ccg-player");
        String gameId = createTennisGame(owner, "PUBLIC");
        owner.document("""
                        mutation { addGameParticipant(input: { individual: { gameId: %s, userId: %d } }) {
                          __typename
                        } }
                        """.formatted(gameId, getCurrentUserId(player)))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");

        cancel(owner, gameId).path("cancelGame.__typename").entity(String.class).isEqualTo("CancelGameResponse");

        // The fan-out listener's publication completes only after it ran, so this is not a timed wait.
        awaitEventPublicationsCompleted();
        assertThat(notificationsOfType(player, "GameCancelledNotification")).isEmpty();
    }

    /**
     * Both writers queue behind a held game-row lock, cancel first, so cancel commits before
     * {@code updateGame} writes. {@code updateGame} must then not put SCHEDULED back: its lock makes it
     * read the committed CANCELLED row, and {@code @DynamicUpdate} keeps its UPDATE off
     * {@code game_status}. Without both, its stale full-row UPDATE reverts the status.
     */
    @Test
    void updateGameVsCancel_statusNotReverted() throws Exception {
        String gameId = createTennisGame(owner, "PUBLIC");

        try (ExecutorService pool = Executors.newFixedThreadPool(2);
                GameRowLockGate gate =
                        new GameRowLockGate(transactionManager, gameRepository, jdbcTemplate, Long.valueOf(gameId))) {
            gate.hold();
            Future<String> cancel = pool.submit(() -> cancel(owner, gameId)
                    .path("cancelGame.__typename")
                    .entity(String.class)
                    .get());
            gate.awaitWaiters(1);
            Future<String> update = pool.submit(() -> owner.document("""
                            mutation { updateGame(input: { id: %s, description: "x" }) { __typename } }
                            """.formatted(gameId))
                    .execute()
                    .path("updateGame.__typename")
                    .entity(String.class)
                    .get());

            gate.awaitWaiters(2);
            gate.release();

            assertThat(update.get(10, TimeUnit.SECONDS)).isEqualTo("UpdateGameResponse");
            assertThat(cancel.get(10, TimeUnit.SECONDS)).isEqualTo("CancelGameResponse");
        }

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select game_status, description from game where id = ?", Long.valueOf(gameId));
        assertThat(row).containsEntry("game_status", "CANCELLED").containsEntry("description", "x");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private GraphQlTester.Response cancel(GraphQlTester tester, String gameId) {
        return tester.document("""
                        mutation { cancelGame(input: { gameId: "%s" }) {
                          __typename
                          ... on CancelGameResponse { game { id gameStatus } }
                          ... on GameNotFoundError { message gameId }
                          ... on InsufficientGameRoleError { message gameId }
                          ... on InvalidGameStatusTransitionError { message currentStatus }
                        } }
                        """.formatted(gameId)).execute();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cancelPayload(HttpGraphQlTester tester, String gameId) {
        return cancel(tester, gameId).path("cancelGame").entity(Map.class).get();
    }

    /** The payload with the echoed id removed from both the {@code gameId} field and the message. */
    private static Map<String, Object> withoutId(Map<String, Object> payload, String gameId) {
        Map<String, Object> normalized = new HashMap<>(payload);
        normalized.remove("gameId");
        normalized.put("message", ((String) payload.get("message")).replace(gameId, "<id>"));
        return normalized;
    }

    private String createTennisGame(HttpGraphQlTester tester, String visibility) {
        return tester.document("""
                        mutation { createGame(input: { tennis: {
                          startDate: "%s", metadata: { format: SINGLES }, visibility: %s
                        } }) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(
                                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS), visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String gameStatus(String gameId) {
        return jdbcTemplate.queryForObject(
                "select game_status from game where id = ?", String.class, Long.valueOf(gameId));
    }

    private String createGroup(HttpGraphQlTester admin) {
        return admin.document("""
                        mutation { createGroup(input: { name: "Weekly Hoops", timezone: "America/New_York" }) {
                          ... on CreateGroupResponse { group { id } }
                        } }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    private void addGroupMember(HttpGraphQlTester admin, String groupId, Long userId) {
        admin.document("""
                        mutation { addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    /** Weekly on today's weekday at 18:00 New York, anchored two weeks back, so today is an occurrence. */
    private String createSeries(HttpGraphQlTester admin, String groupId) {
        String dtstart = ZonedDateTime.of(LocalDate.now(NEW_YORK).minusWeeks(2), LocalTime.of(18, 0), NEW_YORK)
                .toInstant()
                .toString();
        return admin.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "Weekly Run", rrule: "FREQ=WEEKLY", dtstart: "%s",
                          durationMinutes: 90, sportType: BASKETBALL, locationName: "Rec Center",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) { ... on CreateGameSeriesResponse { series { id } } } }
                        """.formatted(groupId, dtstart))
                .execute()
                .path("createGameSeries.series.id")
                .entity(String.class)
                .get();
    }

    private String materializeToday(HttpGraphQlTester member, String seriesId) {
        return member.document("""
                        mutation { createGameFromSeriesOccurrence(input: { seriesId: %s, occurrenceDate: "%s" }) {
                          ... on CreateGameFromSeriesOccurrenceResponse { game { id } }
                        } }
                        """.formatted(seriesId, LocalDate.now(NEW_YORK)))
                .execute()
                .path("createGameFromSeriesOccurrence.game.id")
                .entity(String.class)
                .get();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> notificationsOfType(HttpGraphQlTester tester, String typename) {
        List<Map<String, Object>> edges = (List<Map<String, Object>>) (List<?>) tester.document("""
                        query { notifications(first: 50) { edges { node {
                          __typename
                          ... on GameCancelledNotification { game { id } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges")
                .entityList(Map.class)
                .get();
        return edges.stream()
                .map(edge -> (Map<String, Object>) edge.get("node"))
                .filter(node -> typename.equals(node.get("__typename")))
                .toList();
    }

    /** Waits until every Spring Modulith event publication, including the fan-out listener's, completed. */
    private void awaitEventPublicationsCompleted() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(50))
                .until(() -> jdbcTemplate.queryForObject(
                                "select count(*) from event_publication where completion_date is null", Long.class)
                        == 0L);
    }
}
