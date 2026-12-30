package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static com.wilton.playground.integration.StatsTestClient.assertAssistsSaved;
import static com.wilton.playground.integration.StatsTestClient.saveAssists;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

class ConfirmFinalizesIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    private record SportScenario(String sportType, String gameDefaults, String higherScore, String lowerScore) {

        @Override
        public String toString() {
            return sportType;
        }
    }

    private static final SportScenario BASKETBALL = new SportScenario(
            "BASKETBALL", "basketball: { format: FIVE_ON_FIVE, periods: 4 }", "{ points: 5 }", "{ points: 1 }");

    static Stream<Arguments> leagueSports() {
        return Stream.of(
                        BASKETBALL,
                        new SportScenario("BASEBALL", "baseball: { innings: 9 }", "{ points: 5 }", "{ points: 1 }"),
                        new SportScenario(
                                "FOOTBALL",
                                "football: { format: FLAG_FOOTBALL, periods: 4 }",
                                "{ points: 5 }",
                                "{ points: 1 }"),
                        new SportScenario(
                                "TENNIS",
                                "tennis: { format: DOUBLES, bestOf: 3 }",
                                "{ tennisSets: [{ games: 6 }, { games: 6 }] }",
                                "{ tennisSets: [{ games: 3 }, { games: 4 }] }"),
                        new SportScenario(
                                "PICKLEBALL",
                                "pickleball: { format: DOUBLES, bestOf: 3 }",
                                "{ sets: [{ points: 11 }, { points: 11 }] }",
                                "{ sets: [{ points: 7 }, { points: 9 }] }"),
                        new SportScenario(
                                "VOLLEYBALL",
                                "volleyball: { format: INDOOR, bestOf: 3 }",
                                "{ sets: [{ points: 25 }, { points: 25 }] }",
                                "{ sets: [{ points: 20 }, { points: 18 }] }"),
                        new SportScenario(
                                "SOCCER",
                                "soccer: { format: ELEVEN_ON_ELEVEN, periods: 2 }",
                                "{ points: 2 }",
                                "{ points: 0 }"))
                .map(Arguments::of);
    }

    private record Seeded(
            String leagueId, String gameId, String homeSideId, String awaySideId, Long participantUserId) {}

    private HttpGraphQlTester owner;
    private HttpGraphQlTester coAdmin;
    private HttpGraphQlTester participant;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;

    @BeforeEach
    void setUpUsers() {
        owner = provisionedTester("cf-owner");
        coAdmin = provisionedTester("cf-co-admin");
        participant = provisionedTester("cf-participant");
        stranger = provisionedTester("cf-stranger");
        fixtures = new LeagueTestFixtures(owner);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCHEDULED", "IN_PROGRESS", "COMPLETE"})
    void confirm_movesLeagueGameToFinalized(String from) {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        driveTo(from, seeded.gameId());
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);

        confirm(owner, seeded.gameId(), "... on ConfirmGameResultResponse { game { gameStatus outcome } }")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse")
                .path("confirmGameResult.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED")
                .path("confirmGameResult.game.outcome")
                .entity(String.class)
                .isEqualTo("CONFIRMED");
        assertThat(gameStatus(owner, seeded.gameId())).isEqualTo("FINALIZED");
    }

    @Test
    void confirm_answersWithTheSides_andTheOneThatWon() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);

        confirm(owner, seeded.gameId(), """
                        ... on ConfirmGameResultResponse { game {
                          participationType
                          sides { id }
                          result { winnerSide {
                            id name can(action: JOIN)
                            score { ... on PointsScore { points } }
                            athletes { person { user { id } } }
                          } }
                        } }
                        """).path("confirmGameResult.game").matchesJsonStrictly("""
                        {
                          "participationType": "TEAM",
                          "sides": [{ "id": "%1$s" }, { "id": "%2$s" }],
                          "result": { "winnerSide": {
                            "id": "%1$s", "name": "Reds", "can": false,
                            "score": { "points": 3 },
                            "athletes": [{ "person": { "user": { "id": "%3$d" } } }]
                          } }
                        }
                        """.formatted(
                        seeded.homeSideId(), seeded.awaySideId(), seeded.participantUserId()));
    }

    @ParameterizedTest
    @MethodSource("leagueSports")
    void afterConfirm_ownerScoreEditAllowed_participantDenied(SportScenario sport) {
        Seeded seeded = seed(sport, "PUBLIC");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        assertThat(saveHomeWin(owner, sport, seeded)).isEqualTo("SaveGameScoreResponse");
        assertThat(saveHomeWin(participant, sport, seeded)).isEqualTo("RefusedError");
    }

    @Test
    void afterConfirm_participantPerPlayerStatCreateDenied_ownerAllowed() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        startGame(owner, seeded.gameId());
        Long place = rosters.placeOf(seeded.gameId(), seeded.participantUserId());
        assertAssistsSaved(saveAssists(participant, place, seeded.gameId(), 3), 3);
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        assertRefusedError(saveAssists(participant, place, seeded.gameId(), 4));
        assertAssistsSaved(saveAssists(owner, place, seeded.gameId(), 5), 5);
    }

    @Test
    void leagueAdminNotOwner_correctsFinalizedScore() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.addMember(seeded.leagueId(), coAdmin, getCurrentUserId(coAdmin));
        fixtures.changeRole(seeded.leagueId(), getCurrentUserId(coAdmin), "ADMIN");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        assertThat(savePoints(coAdmin, seeded.gameId(), seeded.homeSideId(), 0, seeded.awaySideId(), 1))
                .isEqualTo("SaveGameScoreResponse");
    }

    @Test
    void confirm_secondConfirm_returnsAlreadyConfirmed() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.addMember(seeded.leagueId(), coAdmin, getCurrentUserId(coAdmin));
        fixtures.changeRole(seeded.leagueId(), getCurrentUserId(coAdmin), "ADMIN");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        confirm(coAdmin, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError");
    }

    @Test
    void confirm_onOwnerFinalizedGame_returnsGameNotReportable() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        driveTo("COMPLETE", seeded.gameId());
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);
        finalizeAsOwner(seeded.gameId());

        confirm(owner, seeded.gameId(), "... on GameNotReportableError { gameStatus }")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("confirmGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void report_withoutAScore_isRefused_andATotalOutOfRange_isNotAccepted() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");

        assertThat(reportAnswer("reportGameResult(input: { gameId: \"%s\" })".formatted(seeded.gameId())))
                .isEqualTo("RefusedError");
        assertThat(reportAnswer(
                        LeagueTestFixtures.report(seeded.gameId(), seeded.homeSideId(), 1000, seeded.awaySideId(), 1)))
                .isEqualTo("InputError");

        assertThat(outcome(seeded.gameId())).isEqualTo("NOT_REPORTED");
    }

    @Test
    void aTie_isConfirmed() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 2, seeded.awaySideId(), 2);

        confirm(
                        owner,
                        seeded.gameId(),
                        "... on ConfirmGameResultResponse {"
                                + " result { winnerSide { id } } game { gameStatus outcome } }")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse")
                .path("confirmGameResult.result.winnerSide")
                .valueIsNull()
                .path("confirmGameResult.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED")
                .path("confirmGameResult.game.outcome")
                .entity(String.class)
                .isEqualTo("CONFIRMED");
        assertThat(gameStatus(owner, seeded.gameId())).isEqualTo("FINALIZED");
    }

    @Test
    void confirm_strangerOnUnlistedLeague_getsGameNotFoundError_identicalToNonexistent() {
        Seeded seeded = seed(BASKETBALL, "UNLISTED");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);
        String missingGameId = "999999";

        GraphQlTester.Response unreadable =
                confirm(stranger, seeded.gameId(), "... on GameNotFoundError { message gameId }");
        GraphQlTester.Response nonexistent =
                confirm(stranger, missingGameId, "... on GameNotFoundError { message gameId }");

        unreadable
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo(seeded.gameId());
        nonexistent
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo(missingGameId);
        assertThat(message(unreadable).replace(seeded.gameId(), "<id>"))
                .isEqualTo(message(nonexistent).replace(missingGameId, "<id>"));
        assertThat(gameStatus(owner, seeded.gameId())).isEqualTo("SCHEDULED");
    }

    @Test
    void confirm_responseCarriesFinalizedGame() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);

        confirm(
                        owner,
                        seeded.gameId(),
                        "... on ConfirmGameResultResponse { result { confirmedAt } game { id gameStatus outcome } }")
                .path("confirmGameResult.result.confirmedAt")
                .hasValue()
                .path("confirmGameResult.game.id")
                .entity(String.class)
                .isEqualTo(seeded.gameId())
                .path("confirmGameResult.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED")
                .path("confirmGameResult.game.outcome")
                .entity(String.class)
                .isEqualTo("CONFIRMED");
    }

    @Test
    void gameEventsSubscriber_seesFinalizedWithConfirmedOutcome() throws InterruptedException {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeSideId(), 3, seeded.awaySideId(), 1);

        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester("cf-owner")
                .document("""
                        subscription {
                          gameEvents(gameId: %s) { __typename ... on GameChangedEvent { game { gameStatus outcome } } }
                        }
                        """.formatted(seeded.gameId()))
                .executeSubscription()
                .toFlux()
                .skip(1)
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            confirm(owner, seeded.gameId(), "")
                    .path("confirmGameResult.__typename")
                    .entity(String.class)
                    .isEqualTo("ConfirmGameResultResponse");

            GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(push).as("subscription push").isNotNull();
            push.path("gameEvents.__typename")
                    .entity(String.class)
                    .isEqualTo("GameChangedEvent")
                    .path("gameEvents.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("FINALIZED")
                    .path("gameEvents.game.outcome")
                    .entity(String.class)
                    .isEqualTo("CONFIRMED");
        } finally {
            subscription.dispose();
        }
    }

    private Seeded seed(SportScenario sport, String leagueVisibility) {
        String orgId = fixtures.createOrganization("Confirm Org");
        String leagueId = fixtures.createLeague(orgId, "Confirm League", leagueVisibility, sport.gameDefaults());
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        Long participantId = getCurrentUserId(participant);
        fixtures.addMember(leagueId, participant, participantId);
        fixtures.rosterAndCaptain(redsId, fixtures.memberId(leagueId, participantId), null);
        String gameId = fixtures.scheduleGame(seasonId, redsId, bluesId, "PUBLIC");
        return new Seeded(
                leagueId, gameId, fixtures.sideId(gameId, "Reds"), fixtures.sideId(gameId, "Blues"), participantId);
    }

    private void driveTo(String status, String gameId) {
        if (status.equals("SCHEDULED")) {
            return;
        }
        startGame(owner, gameId);
        if (status.equals("COMPLETE")) {
            owner.document("""
                            mutation { endGame(input: { id: %s }) { ... on EndGameResponse { game { id } } } }
                            """.formatted(gameId))
                    .execute()
                    .path("endGame.game.id")
                    .hasValue();
        }
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation { startGame(input: { id: %s }) { ... on StartGameResponse { game { id } } } }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    private void finalizeAsOwner(String gameId) {
        owner.document("""
                        mutation { finalizeGameResults(input: { id: %s }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("finalizeGameResults.__typename")
                .entity(String.class)
                .isEqualTo("FinalizeGameResultsResponse");
    }

    private GraphQlTester.Response confirm(HttpGraphQlTester tester, String gameId, String selection) {
        return tester.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename %s } }
                        """.formatted(gameId, selection)).execute();
    }

    private String reportAnswer(String report) {
        return owner.document("mutation { " + report + " { __typename } }")
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .get();
    }

    private static String saveHomeWin(HttpGraphQlTester tester, SportScenario sport, Seeded seeded) {
        return ScoreFixtures.save(
                tester,
                seeded.gameId(),
                seeded.homeSideId(),
                sport.higherScore(),
                seeded.awaySideId(),
                sport.lowerScore());
    }

    private String gameStatus(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        query { game(id: "%s") { gameStatus } }
                        """.formatted(gameId))
                .execute()
                .path("game.gameStatus")
                .entity(String.class)
                .get();
    }

    private String outcome(String gameId) {
        return owner.document("""
                        query { game(id: "%s") { outcome } }
                        """.formatted(gameId))
                .execute()
                .path("game.outcome")
                .entity(String.class)
                .get();
    }

    private String message(GraphQlTester.Response response) {
        return response.path("confirmGameResult.message").entity(String.class).get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
