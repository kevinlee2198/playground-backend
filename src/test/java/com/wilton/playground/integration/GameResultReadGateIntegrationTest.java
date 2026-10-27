package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

/**
 * {@code Game.result} and {@code Game.outcome} are read-gated by league readability: a PUBLIC game in an
 * UNLISTED league shows strangers no result and the outcome of a non-league game, never the
 * reported/confirmed state.
 */
class GameResultReadGateIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static final String MEMBER_SUB = "result-gate-member";

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long memberId;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String gameId;

    @BeforeEach
    void seedReportedGameInUnlistedLeague() {
        admin = provisionedTester("result-gate-admin");
        HttpGraphQlTester homeCaptain = provisionedTester("result-gate-home");
        HttpGraphQlTester awayCaptain = provisionedTester("result-gate-away");
        member = provisionedTester(MEMBER_SUB);
        stranger = provisionedTester("result-gate-stranger");
        Long homeId = getCurrentUserId(homeCaptain);
        Long awayId = getCurrentUserId(awayCaptain);
        memberId = getCurrentUserId(member);
        fixtures = new LeagueTestFixtures(admin);

        String orgId = fixtures.createOrganization("Metro");
        leagueId = fixtures.createLeague(orgId, "Hidden", "UNLISTED");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, homeCaptain, homeId);
        fixtures.addMember(leagueId, awayCaptain, awayId);
        fixtures.addMember(leagueId, member, memberId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayId), awayId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, memberId), null);
        gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");

        // Home captain reports 90-80 atomically; the result stays unconfirmed.
        homeCaptain
                .document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 90 },
                            { teamInstanceId: "%s", value: 80 }
                          ] } }
                        }) { __typename } }
                        """.formatted(
                        gameId, fixtures.teamInstanceId(gameId, "Reds"), fixtures.teamInstanceId(gameId, "Blues")))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    @Test
    void strangerOnPublicGameInUnlistedLeague_getsNullResultAndNonLeagueOutcome() {
        for (GraphQlTester viewer : List.of(stranger, graphQlTester)) {
            resultAndOutcome(viewer)
                    .path("game.result")
                    .valueIsNull()
                    .path("game.outcome")
                    .entity(String.class)
                    .isEqualTo("SCORE_ENTERED");
        }
    }

    @Test
    void member_seesResultAndReportedOutcome() {
        resultAndOutcome(member)
                .path("game.result.reportedAt")
                .hasValue()
                .path("game.result.reportedBy.id")
                .hasValue()
                .path("game.outcome")
                .entity(String.class)
                .isEqualTo("REPORTED_AWAITING_CONFIRM");
    }

    @Test
    void removedMemberMidSubscription_losesLeagueGatedFieldsOnNextPush() throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester(MEMBER_SUB)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) {
                            game { league { id } viewerLeagueRole result { reportedAt } outcome }
                          }
                        }
                        """.formatted(gameId))
                .executeSubscription()
                .toFlux()
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            // Push 1: still a member, so the league-gated fields resolve.
            executeGameTransition("startGame", "StartGameResponse");
            GraphQlTester.Response first = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(first).as("first push").isNotNull();
            first.path("gameEvents.game.league.id")
                    .entity(String.class)
                    .isEqualTo(leagueId)
                    .path("gameEvents.game.viewerLeagueRole")
                    .entity(String.class)
                    .isEqualTo("PARTICIPANT")
                    .path("gameEvents.game.result.reportedAt")
                    .hasValue();

            fixtures.removeMember(leagueId, memberId);

            // Push 2: the same subscriber no longer reads the league.
            executeGameTransition("endGame", "EndGameResponse");
            GraphQlTester.Response second = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(second).as("second push").isNotNull();
            second.path("gameEvents.game.league")
                    .valueIsNull()
                    .path("gameEvents.game.viewerLeagueRole")
                    .valueIsNull()
                    .path("gameEvents.game.result")
                    .valueIsNull();
            String outcome =
                    second.path("gameEvents.game.outcome").entity(String.class).get();
            assertThat(outcome).isEqualTo("SCORE_ENTERED");
        } finally {
            subscription.dispose();
        }
    }

    private void executeGameTransition(String mutation, String responseType) {
        admin.document("""
                        mutation { %s(input: { id: %s }) { __typename } }
                        """.formatted(mutation, gameId))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .isEqualTo(responseType);
    }

    private GraphQlTester.Response resultAndOutcome(GraphQlTester tester) {
        GraphQlTester.Response response = tester.document("""
                        query { game(id: "%s") { outcome result { reportedAt reportedBy { id } } } }
                        """.formatted(gameId)).execute();
        response.errors().verify();
        return response;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
