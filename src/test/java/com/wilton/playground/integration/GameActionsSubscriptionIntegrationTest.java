package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.Action;
import com.wilton.playground.core.service.GameQuestion;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.Disposable;

class GameActionsSubscriptionIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;
    private static final String OWNER_SUB = "gas-owner";
    private static final String STRANGER_SUB = "gas-stranger";

    private Account owner;

    @BeforeEach
    void provisionOwner() {
        owner = account(OWNER_SUB);
    }

    @Test
    void statusChange_flipsStartAndEnd_inPush() throws InterruptedException {
        String gameId = createTennisSinglesGameAndGetId(owner.tester());
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(
                authenticatedWsTester(OWNER_SUB),
                gameId,
                "game { start: can(action: START) end: can(action: END) }",
                pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            startGame(gameId);

            nextPush(pushes)
                    .path("gameEvents.game.start")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("gameEvents.game.end")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void aTeamThatFillsUp_losesJoin_inPush() throws InterruptedException {
        account(STRANGER_SUB);
        String gameId = createPublicDoublesGame();
        String teamId = addTeam(gameId);
        Account first = account("gas-first-player");
        Account second = account("gas-second-player");
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(
                authenticatedWsTester(STRANGER_SUB),
                gameId,
                "game { participants(first: 10) { edges { node { ... on TeamInstance { can(action: JOIN) } } } } }",
                pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            addToTeam(teamId, first);
            assertTeamJoin(nextPush(pushes), true);

            addToTeam(teamId, second);
            assertTeamJoin(nextPush(pushes), false);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void anonymousSubscriber_mayDoNothing_viewerLeagueRoleNull() throws InterruptedException {
        String gameId = scheduleLeagueGame();
        String everyAction = GameQuestion.ACTIONS_ON_A_GAME.stream()
                .map(action -> "%s: can(action: %s)".formatted(action, action))
                .collect(Collectors.joining(" "));
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(
                unauthenticatedWsTester(), gameId, "game { viewerLeagueRole %s }".formatted(everyAction), pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            startGame(gameId);

            GraphQlTester.Response push = nextPush(pushes);
            push.path("gameEvents.game.viewerLeagueRole").valueIsNull();
            for (Action action : GameQuestion.ACTIONS_ON_A_GAME) {
                push.path("gameEvents.game." + action).entity(Boolean.class).isEqualTo(false);
            }
        } finally {
            subscription.dispose();
        }
    }

    private static void assertTeamJoin(GraphQlTester.Response push, boolean expected) {
        push.path("gameEvents.__typename")
                .entity(String.class)
                .isEqualTo("GameChangedEvent")
                .path("gameEvents.game.participants.edges[0].node.can")
                .entity(Boolean.class)
                .isEqualTo(expected);
    }

    private String createPublicDoublesGame() {
        Map<String, Object> created =
                mutation(owner, """
                createGame(input: {
                  requestId: "%s", sport: { tennis: { format: DOUBLES } }, localStart: "2026-04-01T18:00", timeZone: "UTC", visibility: PUBLIC
                })
                """.formatted(UUID.randomUUID()), "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private String addTeam(String gameId) {
        Map<String, Object> added = mutation(
                owner,
                "addGameParticipant(input: { teamInstance: { requestId: \"%s\", gameId: %s, name: \"Home\" } })"
                        .formatted(UUID.randomUUID(), gameId),
                "... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }");
        return (String) map(added.get("participant")).get("id");
    }

    private void addToTeam(String teamId, Account player) {
        assertThat(mutationTypename(
                        owner,
                        "addUserToTeamInstance(input: { teamInstanceId: %s, userId: %s })"
                                .formatted(teamId, player.id())))
                .isEqualTo("AddUserToTeamInstanceResponse");
    }

    private String scheduleLeagueGame() {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner.tester());
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Push Org"), "Push League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        return fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Reds"),
                fixtures.createTeam(seasonId, "Blues"),
                "PUBLIC");
    }

    private void startGame(String gameId) {
        assertThat(mutationTypename(owner, "startGame(input: { id: %s })".formatted(gameId)))
                .isEqualTo("StartGameResponse");
    }

    private static Disposable subscribe(
            WebSocketGraphQlTester wsTester,
            String gameId,
            String selection,
            BlockingQueue<GraphQlTester.Response> pushes) {
        return wsTester.document("""
                        subscription {
                          gameEvents(gameId: %s) { __typename ... on GameChangedEvent { %s } }
                        }
                        """.formatted(gameId, selection))
                .executeSubscription()
                .toFlux()
                .skip(1)
                .subscribe(pushes::add);
    }

    private static GraphQlTester.Response nextPush(BlockingQueue<GraphQlTester.Response> pushes)
            throws InterruptedException {
        GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(push).as("subscription push").isNotNull();
        return push;
    }
}
