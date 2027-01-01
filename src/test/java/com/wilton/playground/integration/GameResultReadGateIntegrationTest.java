package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

class GameResultReadGateIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private static final String MEMBER_SUB = "result-gate-member";

    private HttpGraphQlTester admin;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester member;
    private HttpGraphQlTester standIn;
    private Long memberId;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String gameId;

    @BeforeEach
    void seedReportedGameInUnlistedLeague() {
        admin = provisionedTester("result-gate-admin");
        homeCaptain = provisionedTester("result-gate-home");
        HttpGraphQlTester awayCaptain = provisionedTester("result-gate-away");
        member = provisionedTester(MEMBER_SUB);
        standIn = provisionedTester("result-gate-stand-in");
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
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.memberId(leagueId, awayId), awayId);
        fixtures.rosterAndCaptain(bluesId, fixtures.memberId(leagueId, memberId), null);
        gameId = fixtures.scheduleGameThatHasBegun(seasonId, redsId, bluesId, "PUBLIC");

        report(homeCaptain);
    }

    @Test
    void whoSeesTheGame_seesItsResult_alsoAStandInWhoIsNotInTheUnlistedLeague() {
        RosterMutations.sideFrom(
                admin, RosterMutations.addToTeam(gameId, fixtures.sideId(gameId, "Blues"), getCurrentUserId(standIn)));

        for (HttpGraphQlTester reader : List.of(member, standIn)) {
            GraphQlTester.Response response =
                    reader.document("""
                            query { game(id: "%s") { result { state isStated } } }
                            """.formatted(gameId)).execute();
            response.errors().verify();
            response.path("game.result")
                    .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .isEqualTo(Map.of("state", "NOT_CONFIRMED", "isStated", false));
        }
    }

    @Test
    void removedMemberMidSubscription_losesLeagueGatedFieldsOnNextPush() throws InterruptedException {
        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester(MEMBER_SUB)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) {
                            ... on GameChangedEvent {
                              game { league { id } viewerLeagueRole result { state } }
                            }
                          }
                        }
                        """.formatted(gameId))
                .executeSubscription()
                .toFlux()
                .skip(1)
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            MemberTestFixtures.does(homeCaptain, LeagueTestFixtures.withdraw(gameId));
            GraphQlTester.Response first = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(first).as("first push").isNotNull();
            first.path("gameEvents.game.league.id")
                    .entity(String.class)
                    .isEqualTo(leagueId)
                    .path("gameEvents.game.viewerLeagueRole")
                    .entity(String.class)
                    .isEqualTo("PARTICIPANT")
                    .path("gameEvents.game.result")
                    .valueIsNull();

            fixtures.removeMember(leagueId, memberId);

            MemberTestFixtures.does(admin, "startGame(input: { id: %s })".formatted(gameId));
            GraphQlTester.Response second = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(second).as("second push").isNotNull();
            second.path("gameEvents.game.league")
                    .valueIsNull()
                    .path("gameEvents.game.viewerLeagueRole")
                    .valueIsNull();
        } finally {
            subscription.dispose();
        }
    }

    private void report(HttpGraphQlTester reporter) {
        fixtures.reportWithScore(
                reporter, gameId, fixtures.sideId(gameId, "Reds"), 90, fixtures.sideId(gameId, "Blues"), 80);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
