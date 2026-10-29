package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;
import reactor.core.Disposable;

/**
 * I2: {@code Game.viewerCan} is memoised per resolution in the principal's attributes, so every
 * {@code gameEvents} push must re-resolve it for the subscriber instead of replaying the first push's flags.
 */
class GameViewerCanSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static final String HOME_CAPTAIN_SUB = "gvc-home-captain";
    private static final String AWAY_CAPTAIN_SUB = "gvc-away-captain";
    private static final String OWNER_SUB = "gvc-owner";

    private static final String RESULT_FLAGS = "game { viewerCan { reportResult confirmResult disputeResult } }";

    private HttpGraphQlTester owner;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private LeagueTestFixtures fixtures;
    private String gameId;
    private String homeTi;
    private String awayTi;

    @BeforeEach
    void seedCaptainedGame() {
        owner = provisionedTester(OWNER_SUB);
        homeCaptain = provisionedTester(HOME_CAPTAIN_SUB);
        awayCaptain = provisionedTester(AWAY_CAPTAIN_SUB);
        fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("ViewerCan Push Org");
        String leagueId = fixtures.createLeague(orgId, "ViewerCan Push League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        Long homeCaptainId = getCurrentUserId(homeCaptain);
        Long awayCaptainId = getCurrentUserId(awayCaptain);
        fixtures.addMember(leagueId, homeCaptain, homeCaptainId);
        fixtures.addMember(leagueId, awayCaptain, awayCaptainId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, homeCaptainId), homeCaptainId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayCaptainId), awayCaptainId);
        gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        homeTi = fixtures.teamInstanceId(gameId, "Reds");
        awayTi = fixtures.teamInstanceId(gameId, "Blues");
    }

    @Test
    void statusChange_flipsStartAndEnd_inPush() throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription =
                subscribe(authenticatedWsTester(OWNER_SUB), "game { viewerCan { start end } }", pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            owner.document("""
                            mutation { startGame(input: { id: %s }) { __typename } }
                            """.formatted(gameId))
                    .execute()
                    .path("startGame.__typename")
                    .entity(String.class)
                    .isEqualTo("StartGameResponse");

            nextPush(pushes)
                    .path("gameEvents.game.viewerCan.start")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("gameEvents.game.viewerCan.end")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void opposingCaptain_confirmResultFlipsFalseToTrue_afterReport_thenBothFalse_afterConfirm()
            throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(authenticatedWsTester(AWAY_CAPTAIN_SUB), RESULT_FLAGS, pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            // Push 1: GameScoreUpdatedEvent, nothing reported yet.
            setTeamScore(owner, homeTi, 2);
            assertFlags(nextPush(pushes), "GameScoreUpdatedEvent", true, false, false);

            // Push 2: GameResultChangedEvent. The reporter's opponent can now confirm or dispute.
            fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
            assertFlags(nextPush(pushes), "GameResultChangedEvent", false, true, true);

            // Push 3: GameResultsFinalizedEvent. The result is settled, so every result flag is false.
            awayCaptain
                    .document("""
                            mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                            """.formatted(gameId))
                    .execute()
                    .path("confirmGameResult.__typename")
                    .entity(String.class)
                    .isEqualTo("ConfirmGameResultResponse");
            assertFlags(nextPush(pushes), "GameResultsFinalizedEvent", false, false, false);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void opposingCaptain_disputeFlipsConfirmBackToFalse() throws InterruptedException {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(authenticatedWsTester(AWAY_CAPTAIN_SUB), RESULT_FLAGS, pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            awayCaptain
                    .document("""
                            mutation { disputeGameResult(input: { gameId: "%s", note: "wrong score" }) {
                              __typename
                            } }
                            """.formatted(gameId))
                    .execute()
                    .path("disputeGameResult.__typename")
                    .entity(String.class)
                    .isEqualTo("DisputeGameResultResponse");

            assertFlags(nextPush(pushes), "GameResultChangedEvent", true, false, false);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void anonymousSubscriber_viewerCanAllFalse_viewerLeagueRoleNull() throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(unauthenticatedWsTester(), """
                game { viewerLeagueRole viewerCan {
                  update delete start end cancel finalizeResults unfinalizeResults manageEditors invite
                  enterStats enterOwnStats join addParticipants addMedia moderateMedia
                  reportResult confirmResult disputeResult voidResult reschedule forfeit
                } }
                """, pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            owner.document("""
                            mutation { startGame(input: { id: %s }) { __typename } }
                            """.formatted(gameId))
                    .execute()
                    .path("startGame.__typename")
                    .entity(String.class)
                    .isEqualTo("StartGameResponse");

            GraphQlTester.Response push = nextPush(pushes);
            push.path("gameEvents.game.viewerLeagueRole").valueIsNull();
            for (String flag : new String[] {
                "update",
                "delete",
                "start",
                "end",
                "cancel",
                "finalizeResults",
                "unfinalizeResults",
                "manageEditors",
                "invite",
                "enterStats",
                "enterOwnStats",
                "join",
                "addParticipants",
                "addMedia",
                "moderateMedia",
                "reportResult",
                "confirmResult",
                "disputeResult",
                "voidResult",
                "reschedule",
                "forfeit"
            }) {
                push.path("gameEvents.game.viewerCan." + flag)
                        .entity(Boolean.class)
                        .isEqualTo(false);
            }
        } finally {
            subscription.dispose();
        }
    }

    private void assertFlags(
            GraphQlTester.Response push, String eventType, boolean report, boolean confirm, boolean dispute) {
        push.path("gameEvents.__typename")
                .entity(String.class)
                .isEqualTo(eventType)
                .path("gameEvents.game.viewerCan.reportResult")
                .entity(Boolean.class)
                .isEqualTo(report)
                .path("gameEvents.game.viewerCan.confirmResult")
                .entity(Boolean.class)
                .isEqualTo(confirm)
                .path("gameEvents.game.viewerCan.disputeResult")
                .entity(Boolean.class)
                .isEqualTo(dispute);
    }

    private void setTeamScore(HttpGraphQlTester tester, String teamInstanceId, int score) {
        tester.document("""
                        mutation { updateGameParticipant(input: { teamInstance: {
                          id: %s, metadata: { basketball: { score: %d } }
                        } }) { __typename } }
                        """.formatted(teamInstanceId, score))
                .execute()
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");
    }

    private Disposable subscribe(
            WebSocketGraphQlTester wsTester, String selection, BlockingQueue<GraphQlTester.Response> pushes) {
        return wsTester.document("""
                        subscription {
                          gameEvents(gameId: %s) { __typename %s }
                        }
                        """.formatted(gameId, selection))
                .executeSubscription()
                .toFlux()
                .subscribe(pushes::add);
    }

    private GraphQlTester.Response nextPush(BlockingQueue<GraphQlTester.Response> pushes) throws InterruptedException {
        GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(push).as("subscription push").isNotNull();
        return push;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
