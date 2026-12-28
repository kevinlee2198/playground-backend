package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.repository.GameRepository;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.test.StepVerifier;

class CoreCancelGameIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(10);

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
    void groupAdmin_cancelsOccurrenceGame_andTheOtherPlayerHears() {
        HttpGraphQlTester groupAdmin = provisionedTester("ccg-group-admin");
        HttpGraphQlTester member = provisionedTester("ccg-group-member");
        String groupId = createGroup(groupAdmin);
        addGroupMember(groupAdmin, groupId, getCurrentUserId(member));
        String seriesId = createSeries(groupAdmin, groupId);
        String gameId = materializeToday(member, seriesId);
        addTeam(member, gameId, groupAdmin, member);

        cancel(groupAdmin, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse")
                .path("cancelGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");

        assertOnlyThisPlayerHears(member, gameId);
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

        cancel(orgAdmin, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse")
                .path("cancelGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");

        assertOnlyThisPlayerHears(rosterMember, gameId);
    }

    @Test
    void inProgressGame_isRefused() {
        String gameId = createTennisGame(owner, "PUBLIC");
        owner.document("""
                        mutation { startGame(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.__typename")
                .entity(String.class)
                .isEqualTo("StartGameResponse");

        cancel(owner, gameId).path("cancelGame.__typename").entity(String.class).isEqualTo("RefusedError");
        assertThat(gameStatus(gameId)).isEqualTo("IN_PROGRESS");
    }

    @Test
    void stranger_onReadablePublicGame_isRefused() {
        String gameId = createTennisGame(owner, "PUBLIC");

        cancel(stranger, gameId)
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("RefusedError");
        assertThat(gameStatus(gameId)).isEqualTo("SCHEDULED");
    }

    @Test
    void stranger_onPrivateGame_getsTheSameAnswerAsForANonexistentId() {
        String privateId = createTennisGame(owner, "PRIVATE");

        Map<String, Object> forPrivate = cancelPayload(stranger, privateId);
        Map<String, Object> forMissing = cancelPayload(stranger, String.valueOf(Long.MAX_VALUE));

        assertThat(forPrivate).containsEntry("__typename", "RefusedError").isEqualTo(forMissing);
        assertThat(gameStatus(privateId)).isEqualTo("SCHEDULED");
    }

    @Test
    void anonymous_isRejectedWithTopLevelError() {
        String gameId = createTennisGame(owner, "PUBLIC");

        cancel(graphQlTester, gameId)
                .errors()
                .expect(error -> "UNAUTHORIZED".equals(error.getExtensions().get("classification")))
                .verify()
                .path("cancelGame")
                .pathDoesNotExist();
        assertThat(gameStatus(gameId)).isEqualTo("SCHEDULED");
    }

    @Test
    void gameEventsSubscriber_receivesTheCancelledGame() throws InterruptedException {
        String gameId = createTennisGame(owner, "PUBLIC");
        StepVerifier verifier = StepVerifier.create(authenticatedWsTester(OWNER_SUB)
                        .document("""
                                subscription {
                                  gameEvents(gameId: %s) { __typename ... on GameChangedEvent { game { gameStatus } } }
                                }
                                """.formatted(gameId))
                        .executeSubscription()
                        .toFlux()
                        .skip(1))
                .assertNext(response -> response.path("gameEvents.__typename")
                        .entity(String.class)
                        .isEqualTo("GameChangedEvent")
                        .path("gameEvents.game.gameStatus")
                        .entity(String.class)
                        .isEqualTo("CANCELLED"))
                .thenCancel()
                .verifyLater();

        Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

        cancel(owner, gameId).path("cancelGame.__typename").entity(String.class).isEqualTo("CancelGameResponse");

        verifier.verify(VERIFY_TIMEOUT);
    }

    @Test
    void aPickupGameIsCancelled_theOtherPlayerHears_theCancellerAndAGuestDoNot() {
        HttpGraphQlTester player = provisionedTester("ccg-player");
        String gameId = createGame(owner, "basketball: { format: FIVE_ON_FIVE }", "PUBLIC");
        addTeam(owner, gameId, owner, player);
        owner.document("""
                        mutation { addGuestToTeamInstance(input: { teamInstanceId: %d, displayName: "Dave" }) {
                          __typename
                        } }
                        """.formatted(rosters.teamsOf(Long.valueOf(gameId)).getFirst()))
                .execute()
                .path("addGuestToTeamInstance.__typename")
                .entity(String.class)
                .isEqualTo("AddGuestToTeamInstanceResponse");

        cancel(owner, gameId).path("cancelGame.__typename").entity(String.class).isEqualTo("CancelGameResponse");

        assertOnlyThisPlayerHears(player, gameId);
    }

    @Test
    void updateGameVsCancel_theLaterUpdateIsRefused_statusNotReverted() throws Exception {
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

            assertThat(update.get(10, TimeUnit.SECONDS)).isEqualTo("RefusedError");
            assertThat(cancel.get(10, TimeUnit.SECONDS)).isEqualTo("CancelGameResponse");
        }

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "select game_status, description from game where id = ?", Long.valueOf(gameId));
        assertThat(row).containsEntry("game_status", "CANCELLED").containsEntry("description", null);
    }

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
                          ... on RefusedError { message }
                        } }
                        """.formatted(gameId)).execute();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cancelPayload(HttpGraphQlTester tester, String gameId) {
        return cancel(tester, gameId).path("cancelGame").entity(Map.class).get();
    }

    private String createTennisGame(HttpGraphQlTester tester, String visibility) {
        return createGame(tester, "tennis: { format: SINGLES }", visibility);
    }

    private String createGame(HttpGraphQlTester tester, String sport, String visibility) {
        return tester.document("""
                        mutation { createGame(input: {
                          requestId: "%s", localStart: "%s", timeZone: "UTC", sport: { %s }, visibility: %s
                        }) { ... on CreateGameResponse { game { id } } } }
                        """.formatted(
                        UUID.randomUUID(), LocalDateTime.now(ZoneOffset.UTC).plusDays(3), sport, visibility))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private void addTeam(HttpGraphQlTester tester, String gameId, HttpGraphQlTester... players) {
        List<Long> userIds =
                Stream.of(players).map(player -> getCurrentUserId(player)).toList();
        tester.document("""
                        mutation { addGameParticipant(input: { teamInstance: {
                          requestId: "%s", gameId: %s, name: "Home", userIds: %s
                        } }) { __typename } }
                        """.formatted(UUID.randomUUID(), gameId, userIds))
                .execute()
                .path("addGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("AddGameParticipantResponse");
    }

    private void assertOnlyThisPlayerHears(HttpGraphQlTester player, String gameId) {
        awaitEventPublicationsCompleted();
        assertThat(jdbcTemplate.queryForList(
                        "select user_id from notification where template = 'GAME_CANCELLED'", Long.class))
                .containsExactly(getCurrentUserId(player));
        assertThat(notificationsOfType(player, "GameCancelledNotification"))
                .singleElement()
                .satisfies(cancelled -> assertThat(cancelled).containsEntry("game", Map.of("id", gameId)));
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

    private String createSeries(HttpGraphQlTester admin, String groupId) {
        LocalDateTime dtstart = LocalDate.now(NEW_YORK).minusWeeks(2).atTime(18, 0);
        return admin.document("""
                        mutation { createGameSeries(input: {
                          groupId: %s, name: "Weekly Run", recurrence: {}, dtstart: "%s",
                          durationMinutes: 90, place: { own: { name: "Rec Center" } },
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

    private void awaitEventPublicationsCompleted() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(50))
                .until(() -> jdbcTemplate.queryForObject(
                                "select count(*) from event_publication where completion_date is null", Long.class)
                        == 0L);
    }
}
