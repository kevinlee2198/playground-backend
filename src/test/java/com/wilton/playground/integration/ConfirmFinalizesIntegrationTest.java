package com.wilton.playground.integration;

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

    private record SportScenario(String sportType, String gameDefaults, String scoreKey, String teamMetadata) {

        String metadata(int score) {
            return teamMetadata.formatted(score);
        }

        @Override
        public String toString() {
            return sportType;
        }
    }

    private static final SportScenario BASKETBALL = new SportScenario(
            "BASKETBALL",
            "basketball: { format: FIVE_ON_FIVE, periods: 4 }",
            "basketball",
            "basketball: { score: %d }");

    static Stream<Arguments> leagueSports() {
        return Stream.of(
                        BASKETBALL,
                        new SportScenario(
                                "BASEBALL", "baseball: { innings: 9 }", "baseball", "baseball: { score: %d }"),
                        new SportScenario(
                                "FOOTBALL",
                                "football: { format: FLAG_FOOTBALL, periods: 4 }",
                                "football",
                                "football: { score: %d }"),
                        new SportScenario(
                                "TENNIS",
                                "tennis: { format: DOUBLES, bestOf: 3 }",
                                "tennis",
                                "tennis: { setsWon: %d, sets: [] }"),
                        new SportScenario(
                                "PICKLEBALL",
                                "pickleball: { format: DOUBLES, bestOf: 3 }",
                                "pickleball",
                                "pickleball: { gamesWon: %d, games: [] }"),
                        new SportScenario(
                                "VOLLEYBALL",
                                "volleyball: { format: INDOOR, bestOf: 3 }",
                                "volleyball",
                                "volleyball: { setsWon: %d, sets: [] }"))
                .map(Arguments::of);
    }

    private record Seeded(String leagueId, String gameId, String homeTi, String awayTi, Long participantUserId) {}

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
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);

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

    @ParameterizedTest
    @MethodSource("leagueSports")
    void afterConfirm_ownerScoreEditAllowed_participantDenied(SportScenario sport) {
        Seeded seeded = seed(sport, "PUBLIC");
        reportWithScore(owner, sport, seeded, 3, 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        updateTeamScore(owner, sport, seeded.homeTi(), 5)
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");
        assertRefusedError(updateTeamScore(participant, sport, seeded.homeTi(), 9));
    }

    @Test
    void afterConfirm_participantPerPlayerStatCreateDenied_ownerAllowed() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        startGame(owner, seeded.gameId());
        assertAssistsSaved(saveAssists(participant, seeded.participantUserId(), seeded.gameId(), 3), 3);
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        assertRefusedError(saveAssists(participant, seeded.participantUserId(), seeded.gameId(), 4));
        assertAssistsSaved(saveAssists(owner, seeded.participantUserId(), seeded.gameId(), 5), 5);
    }

    @Test
    void leagueAdminNotOwner_correctsFinalizedScore() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.addMember(seeded.leagueId(), coAdmin, getCurrentUserId(coAdmin));
        fixtures.promoteToAdmin(seeded.leagueId(), getCurrentUserId(coAdmin));
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);
        confirm(owner, seeded.gameId(), "")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        updateTeamScore(coAdmin, BASKETBALL, seeded.homeTi(), 0)
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");
    }

    @Test
    void confirm_secondConfirm_returnsAlreadyConfirmed() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.addMember(seeded.leagueId(), coAdmin, getCurrentUserId(coAdmin));
        fixtures.promoteToAdmin(seeded.leagueId(), getCurrentUserId(coAdmin));
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);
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
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);
        owner.document("""
                        mutation { finalizeGameResults(input: { id: %s }) { __typename } }
                        """.formatted(seeded.gameId()))
                .execute()
                .path("finalizeGameResults.__typename")
                .entity(String.class)
                .isEqualTo("FinalizeGameResultsResponse");

        confirm(owner, seeded.gameId(), "... on GameNotReportableError { gameStatus }")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("confirmGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void reportWithScore_onOwnerFinalizedGame_returnsGameNotReportable() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        driveTo("COMPLETE", seeded.gameId());
        owner.document("""
                        mutation { finalizeGameResults(input: { id: %s }) { __typename } }
                        """.formatted(seeded.gameId()))
                .execute()
                .path("finalizeGameResults.__typename")
                .entity(String.class)
                .isEqualTo("FinalizeGameResultsResponse");

        owner.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 3 },
                            { teamInstanceId: "%s", value: 1 }
                          ] } }
                        }) { __typename ... on GameNotReportableError { gameStatus } } }
                        """.formatted(seeded.gameId(), seeded.homeTi(), seeded.awayTi()))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("reportGameResultWithScore.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void confirm_tiedScores_returnsScoreNotEntered() {
        Seeded seeded = seed(BASKETBALL, "PUBLIC");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 2, seeded.awayTi(), 1);
        updateTeamScore(owner, BASKETBALL, seeded.awayTi(), 2)
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");

        confirm(owner, seeded.gameId(), "... on ScoreNotEnteredError { gameId }")
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ScoreNotEnteredError");
        assertThat(gameStatus(owner, seeded.gameId())).isEqualTo("SCHEDULED");
    }

    @Test
    void confirm_strangerOnUnlistedLeague_getsGameNotFoundError_identicalToNonexistent() {
        Seeded seeded = seed(BASKETBALL, "UNLISTED");
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);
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
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);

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
        fixtures.reportWithScore(owner, seeded.gameId(), seeded.homeTi(), 3, seeded.awayTi(), 1);

        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester("cf-owner")
                .document("""
                        subscription {
                          gameEvents(gameId: %s) { __typename game { gameStatus outcome } }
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
                    .isEqualTo("GameResultsFinalizedEvent")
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
        String leagueId = fixtures.createLeague(
                orgId, "Confirm League", leagueVisibility, sport.sportType(), sport.gameDefaults());
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        Long participantId = getCurrentUserId(participant);
        fixtures.addMember(leagueId, participant, participantId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, participantId), null);
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        return new Seeded(
                leagueId,
                gameId,
                fixtures.teamInstanceId(gameId, "Reds"),
                fixtures.teamInstanceId(gameId, "Blues"),
                participantId);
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

    private GraphQlTester.Response confirm(HttpGraphQlTester tester, String gameId, String selection) {
        return tester.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename %s } }
                        """.formatted(gameId, selection)).execute();
    }

    private void reportWithScore(HttpGraphQlTester tester, SportScenario sport, Seeded seeded, int home, int away) {
        tester.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { %s: { teamScores: [
                            { teamInstanceId: "%s", value: %d },
                            { teamInstanceId: "%s", value: %d }
                          ] } }
                        }) { __typename } }
                        """.formatted(seeded.gameId(), sport.scoreKey(), seeded.homeTi(), home, seeded.awayTi(), away))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    private GraphQlTester.Response updateTeamScore(
            HttpGraphQlTester tester, SportScenario sport, String teamInstanceId, int score) {
        return tester.document("""
                        mutation { updateGameParticipant(input: { teamInstance: {
                          id: %s, metadata: { %s }
                        } }) { __typename } }
                        """.formatted(teamInstanceId, sport.metadata(score)))
                .execute();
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

    private String message(GraphQlTester.Response response) {
        return response.path("confirmGameResult.message").entity(String.class).get();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
