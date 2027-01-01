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
    private String homeSideId;
    private String awaySideId;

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
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, homeCaptainId), homeCaptainId);
        fixtures.rosterAndCaptain(bluesId, fixtures.memberId(leagueId, awayCaptainId), awayCaptainId);
        gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");
        homeSideId = fixtures.sideId(gameId, "Reds");
        awaySideId = fixtures.sideId(gameId, "Blues");
    }

    @Test
    void opposingCaptainSubscriber_receivesGameChangedEvent_onReport_withAResultNotConfirmed()
            throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(AWAY_CAPTAIN_SUB, "game { result { state } winnerSide { id } }", pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            fixtures.reportWithScore(homeCaptain, gameId, homeSideId, 3, awaySideId, 1);

            nextPush(pushes)
                    .path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameChangedEvent")
                    .path("gameEvents.game.result.state")
                    .entity(String.class)
                    .isEqualTo("NOT_CONFIRMED")
                    .path("gameEvents.game.winnerSide.id")
                    .entity(String.class)
                    .isEqualTo(homeSideId);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void subscriber_receivesGameChangedEvent_onDisputeAndOnReopen_withResultNull() throws InterruptedException {
        fixtures.reportWithScore(homeCaptain, gameId, homeSideId, 3, awaySideId, 1);
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(HOME_CAPTAIN_SUB, "game { result { state } }", pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            MemberTestFixtures.does(awayCaptain, LeagueTestFixtures.dispute(gameId));

            nextPush(pushes)
                    .path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameChangedEvent")
                    .path("gameEvents.game.result")
                    .valueIsNull();

            fixtures.reportWithScore(owner, gameId, homeSideId, 3, awaySideId, 1);
            nextPush(pushes)
                    .path("gameEvents.game.result.state")
                    .entity(String.class)
                    .isEqualTo("FINAL");

            MemberTestFixtures.does(owner, LeagueTestFixtures.reopen(gameId));
            nextPush(pushes).path("gameEvents.game.result").valueIsNull();
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void subscriber_receivesGameChangedEvent_onForfeit_withTheForfeitAsItsResult() throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = subscribe(AWAY_CAPTAIN_SUB, "game { gameStatus result { state } }", pushes);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            owner.document("""
                            mutation { forfeitGame(input: { gameId: "%s", winnerSideId: "%s" }) {
                              __typename
                            } }
                            """.formatted(gameId, homeSideId))
                    .execute()
                    .path("forfeitGame.__typename")
                    .entity(String.class)
                    .isEqualTo("ForfeitGameResponse");

            nextPush(pushes)
                    .path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameChangedEvent")
                    .path("gameEvents.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("COMPLETE")
                    .path("gameEvents.game.result.state")
                    .entity(String.class)
                    .isEqualTo("FORFEIT");
        } finally {
            subscription.dispose();
        }
    }

    private Disposable subscribe(String keycloakSub, String selection, BlockingQueue<GraphQlTester.Response> pushes) {
        return authenticatedWsTester(keycloakSub)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) { __typename ... on GameChangedEvent { %s } }
                        }
                        """.formatted(gameId, selection))
                .executeSubscription()
                .toFlux()
                .skip(1)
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
