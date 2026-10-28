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
import reactor.core.Disposable;

/**
 * O20: report, dispute and forfeit are not covered by a status event of their own, so each pushes a
 * {@code GameResultChangedEvent} that tells an open game page to re-read {@code result}, {@code outcome} and
 * {@code viewerCan}.
 */
class GameResultEventsSubscriptionIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static final String HOME_CAPTAIN_SUB = "gre-home-captain";
    private static final String AWAY_CAPTAIN_SUB = "gre-away-captain";

    private HttpGraphQlTester owner;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private LeagueTestFixtures fixtures;
    private String gameId;
    private String homeTi;
    private String awayTi;

    @BeforeEach
    void seedCaptainedGame() {
        owner = provisionedTester("gre-owner");
        homeCaptain = provisionedTester(HOME_CAPTAIN_SUB);
        awayCaptain = provisionedTester(AWAY_CAPTAIN_SUB);
        fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("Result Events Org");
        String leagueId = fixtures.createLeague(orgId, "Result Events League", "PUBLIC");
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
    void opposingCaptainSubscriber_receivesGameResultChangedEvent_onReport_withOutcomeAwaitingConfirm()
            throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(AWAY_CAPTAIN_SUB, "game { outcome }", pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

            nextPush(pushes)
                    .path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameResultChangedEvent")
                    .path("gameEvents.game.outcome")
                    .entity(String.class)
                    .isEqualTo("REPORTED_AWAITING_CONFIRM");
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void subscriber_receivesGameResultChangedEvent_onDispute_withResultNull() throws InterruptedException {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(HOME_CAPTAIN_SUB, "game { result { id } }", pushes);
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

            nextPush(pushes)
                    .path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameResultChangedEvent")
                    .path("gameEvents.game.result")
                    .valueIsNull();
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void subscriber_receivesGameResultChangedEvent_onForfeit_withStatusForfeited() throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(AWAY_CAPTAIN_SUB, "game { gameStatus outcome }", pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            owner.document("""
                            mutation { forfeitGame(input: { gameId: "%s", winnerTeamInstanceId: "%s" }) {
                              __typename
                            } }
                            """.formatted(gameId, homeTi))
                    .execute()
                    .path("forfeitGame.__typename")
                    .entity(String.class)
                    .isEqualTo("ForfeitGameResponse");

            nextPush(pushes)
                    .path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameResultChangedEvent")
                    .path("gameEvents.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("FORFEITED")
                    .path("gameEvents.game.outcome")
                    .entity(String.class)
                    .isEqualTo("FORFEITED");
        } finally {
            subscription.dispose();
        }
    }

    private Disposable subscribe(String keycloakSub, String selection, BlockingQueue<GraphQlTester.Response> pushes) {
        return authenticatedWsTester(keycloakSub)
                .document("""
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
