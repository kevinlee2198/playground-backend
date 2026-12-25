package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

class LeagueGameResultIntegrationTest extends AbstractIntegrationTest {

    private static final Duration PUSH_TIMEOUT = Duration.ofSeconds(10);
    private static final long SUBSCRIPTION_SETUP_MILLIS = 500;

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void forfeit_winnerTeamInstance_isStoredForfeitWinner_andStandingsReflectWinner() {
        HttpGraphQlTester admin = authenticatedTester("forfeit-admin");
        provisionUser(admin);

        Long orgId = Long.parseLong(createOrganization(admin, "Forfeit Org"));
        Long leagueId = Long.parseLong(createLeague(admin, orgId, "Forfeit League"));
        Long seasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));
        Long redsTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Reds"));
        Long bluesTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Blues"));
        Long gameId = Long.parseLong(createScheduledGame(admin, leagueId, seasonId, redsTeamId, bluesTeamId));

        Long redsTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Reds");

        admin.document("""
                        mutation { forfeitGame(input: { gameId: "%d", winnerTeamInstanceId: "%d" }) {
                          __typename
                          ... on ForfeitGameResponse { game {
                            id gameStatus outcome
                            result { id winnerTeamInstance { id } }
                          } }
                        } }
                        """.formatted(gameId, redsTeamInstanceId))
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("ForfeitGameResponse")
                .path("forfeitGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FORFEITED")
                .path("forfeitGame.game.outcome")
                .entity(String.class)
                .isEqualTo("FORFEITED")
                .path("forfeitGame.game.result.winnerTeamInstance.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(redsTeamInstanceId));

        assertThat(pointsScoreRows(gameId)).as("a forfeit writes no scores").isZero();

        admin.document("""
                        query { league(idOrSlug: "%d") { currentSeason { standings {
                          team { id name } wins losses winPct
                        } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.standings")
                .entityList(Object.class)
                .hasSize(2)
                .path("league.currentSeason.standings[?(@.team.name == 'Reds')].wins")
                .entityList(Integer.class)
                .containsExactly(1)
                .path("league.currentSeason.standings[?(@.team.name == 'Reds')].losses")
                .entityList(Integer.class)
                .containsExactly(0)
                .path("league.currentSeason.standings[?(@.team.name == 'Blues')].wins")
                .entityList(Integer.class)
                .containsExactly(0)
                .path("league.currentSeason.standings[?(@.team.name == 'Blues')].losses")
                .entityList(Integer.class)
                .containsExactly(1);
    }

    @Test
    void rickJourney_scheduleReportConfirmStandings_endToEnd() {
        HttpGraphQlTester admin = authenticatedTester("rick-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Rick Org"));
        Long leagueId = Long.parseLong(createLeague(admin, orgId, "Rick League"));
        Long seasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));

        HttpGraphQlTester rick = authenticatedTester("rick-captain");
        ProvisionedCaptain rickCaptain = provisionLeagueMemberAsCaptain(admin, rick, leagueId, seasonId, "Reds");
        HttpGraphQlTester morty = authenticatedTester("morty-captain");
        ProvisionedCaptain mortyCaptain = provisionLeagueMemberAsCaptain(admin, morty, leagueId, seasonId, "Blues");

        Long gameId = Long.parseLong(
                createScheduledGame(admin, leagueId, seasonId, rickCaptain.teamId(), mortyCaptain.teamId()));
        Long redsTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Reds");
        Long bluesTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Blues");

        rick.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%d",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%d", value: 90 },
                            { teamInstanceId: "%d", value: 80 }
                          ] } }
                        }) {
                          __typename
                          ... on ReportGameResultResponse { result { id reportedBy { id } confirmedAt } }
                        } }
                        """.formatted(gameId, redsTeamInstanceId, bluesTeamInstanceId))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse")
                .path("reportGameResultWithScore.result.confirmedAt")
                .valueIsNull();

        admin.document("""
                        query { game(id: "%d") { outcome } }
                        """.formatted(gameId))
                .execute()
                .path("game.outcome")
                .entity(String.class)
                .isEqualTo("REPORTED_AWAITING_CONFIRM");
        assert queryBasketballScore(redsTeamInstanceId) == 90 : "Reds score should be 90";
        assert queryBasketballScore(bluesTeamInstanceId) == 80 : "Blues score should be 80";

        morty.document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) {
                          __typename
                          ... on ConfirmGameResultResponse { result { id confirmedBy { id } confirmedAt } }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse")
                .path("confirmGameResult.result.confirmedAt")
                .hasValue();

        admin.document("""
                        query { game(id: "%d") { outcome } }
                        """.formatted(gameId))
                .execute()
                .path("game.outcome")
                .entity(String.class)
                .isEqualTo("CONFIRMED");

        admin.document("""
                        query { league(idOrSlug: "%d") { currentSeason { standings {
                          team { name } wins losses winPct
                        } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.standings[?(@.team.name == 'Reds')].wins")
                .entityList(Integer.class)
                .containsExactly(1)
                .path("league.currentSeason.standings[?(@.team.name == 'Blues')].losses")
                .entityList(Integer.class)
                .containsExactly(1);
    }

    @Test
    void ownerEditFlipsWinnerAfterConfirm_flipsStandings_tieIsNotAccepted() {
        HttpGraphQlTester owner = authenticatedTester("standings-owner");
        provisionUser(owner);
        HttpGraphQlTester homeCaptain = authenticatedTester("standings-home");
        provisionUser(homeCaptain);
        HttpGraphQlTester awayCaptain = authenticatedTester("standings-away");
        provisionUser(awayCaptain);
        Long homeId = getCurrentUserId(homeCaptain);
        Long awayId = getCurrentUserId(awayCaptain);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("Standings Org");
        String leagueId = fixtures.createLeague(orgId, "Standings League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.createTeam(seasonId, "Greens");
        fixtures.addMember(leagueId, homeCaptain, homeId);
        fixtures.addMember(leagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayId), awayId);
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        String redsTi = fixtures.teamInstanceId(gameId, "Reds");
        String bluesTi = fixtures.teamInstanceId(gameId, "Blues");

        fixtures.reportWithScore(homeCaptain, gameId, redsTi, 3, bluesTi, 1);
        awayCaptain
                .document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        assertThat(standings(owner, leagueId))
                .containsExactly("Reds:1:1:0:1:1.0", "Blues:2:0:1:1:0.0", "Greens:3:0:0:0:null");

        assertThat(savePoints(owner, gameId, redsTi, 0, bluesTi, 1)).isEqualTo("SaveGameScoreResponse");
        assertThat(standings(owner, leagueId))
                .containsExactly("Blues:1:1:0:1:1.0", "Reds:2:0:1:1:0.0", "Greens:3:0:0:0:null");

        assertThat(savePoints(owner, gameId, redsTi, 1, bluesTi, 1)).isEqualTo("InputError");
        assertThat(queryBasketballScore(Long.valueOf(redsTi))).isZero();
        assertThat(queryBasketballScore(Long.valueOf(bluesTi))).isOne();
        winnerTeamInstance(owner, gameId)
                .path("game.result.winnerTeamInstance.id")
                .entity(String.class)
                .isEqualTo(bluesTi);
        assertThat(standings(owner, leagueId))
                .containsExactly("Blues:1:1:0:1:1.0", "Reds:2:0:1:1:0.0", "Greens:3:0:0:0:null");
    }

    private List<String> standings(HttpGraphQlTester tester, String leagueId) {
        return tester
                .document("""
                        query { league(idOrSlug: "%s") { currentSeason { standings {
                          rank team { name } wins losses gamesPlayed winPct
                        } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.standings")
                .entityList(Map.class)
                .get()
                .stream()
                .map(row -> "%s:%s:%s:%s:%s:%s"
                        .formatted(
                                ((Map<?, ?>) row.get("team")).get("name"),
                                row.get("rank"),
                                row.get("wins"),
                                row.get("losses"),
                                row.get("gamesPlayed"),
                                row.get("winPct")))
                .toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"IN_PROGRESS", "COMPLETE"})
    void aTieBeforeConfirmation_isSaved(String status) {
        LeagueGame game = leagueGame("BASKETBALL", "basketball: { format: FIVE_ON_FIVE, periods: 4 }");
        run(game.owner(), "startGame", game.id());
        if (status.equals("COMPLETE")) {
            run(game.owner(), "endGame", game.id());
        }

        assertThat(savePoints(game.owner(), game.id(), game.reds(), 2, game.blues(), 2))
                .isEqualTo("SaveGameScoreResponse");

        game.owner()
                .document("query { game(id: %s) { gameStatus } }".formatted(game.id()))
                .execute()
                .path("game.gameStatus")
                .entity(String.class)
                .isEqualTo(status);
        assertThat(queryBasketballScore(Long.valueOf(game.reds()))).isEqualTo(2);
        assertThat(queryBasketballScore(Long.valueOf(game.blues()))).isEqualTo(2);
    }

    @Test
    void reportingTheSameTotals_keepsTheSets() {
        LeagueGame game = volleyballGameWithSets();

        reportVolleyball(game, 2, 0);

        assertThat(volleyballScores(game))
                .containsExactlyInAnyOrder(
                        Map.of("setsWon", 2, "sets", List.of(Map.of("points", 25), Map.of("points", 25))),
                        Map.of("setsWon", 0, "sets", List.of(Map.of("points", 20), Map.of("points", 18))));
    }

    @Test
    void reportingOtherTotals_removesThem() {
        LeagueGame game = volleyballGameWithSets();

        reportVolleyball(game, 2, 1);

        assertThat(volleyballScores(game))
                .containsExactlyInAnyOrder(
                        Map.of("setsWon", 2, "sets", List.of()), Map.of("setsWon", 1, "sets", List.of()));
    }

    private LeagueGame volleyballGameWithSets() {
        LeagueGame game = leagueGame("VOLLEYBALL", "volleyball: { format: INDOOR, bestOf: 3 }");
        assertThat(ScoreFixtures.save(
                        game.owner(),
                        game.id(),
                        game.reds(),
                        "{ sets: [{ points: 25 }, { points: 25 }] }",
                        game.blues(),
                        "{ sets: [{ points: 20 }, { points: 18 }] }"))
                .isEqualTo("SaveGameScoreResponse");
        return game;
    }

    private LeagueGame leagueGame(String sportType, String gameDefaults) {
        HttpGraphQlTester owner = authenticatedTester("league-game-owner");
        provisionUser(owner);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(owner);
        String leagueId = fixtures.createLeague(
                fixtures.createOrganization("Score Org"), "Score League", "PUBLIC", sportType, gameDefaults);
        String seasonId = fixtures.createSeason(leagueId);
        String gameId = fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Reds"),
                fixtures.createTeam(seasonId, "Blues"),
                "PUBLIC");
        return new LeagueGame(
                owner, gameId, fixtures.teamInstanceId(gameId, "Reds"), fixtures.teamInstanceId(gameId, "Blues"));
    }

    private static void run(HttpGraphQlTester tester, String mutation, String gameId) {
        tester.document("mutation { %s(input: { id: %s }) { ... on %sResponse { game { id } } } }"
                        .formatted(mutation, gameId, Character.toUpperCase(mutation.charAt(0)) + mutation.substring(1)))
                .execute()
                .path(mutation + ".game.id")
                .hasValue();
    }

    private static void reportVolleyball(LeagueGame game, int reds, int blues) {
        game.owner()
                .document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { volleyball: { teamScores: [
                            { teamInstanceId: "%s", value: %d },
                            { teamInstanceId: "%s", value: %d }
                          ] } }
                        }) { __typename } }
                        """.formatted(game.id(), game.reds(), reds, game.blues(), blues))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("ReportGameResultResponse");
    }

    private static List<Map> volleyballScores(LeagueGame game) {
        return game.owner()
                .document("""
                        query { game(id: %s) { participants(first: 10) { edges { node {
                          ... on TeamInstance { score { ... on SetsScore { setsWon sets { points } } } }
                        } } } } }
                        """.formatted(game.id()))
                .execute()
                .path("game.participants.edges[*].node.score")
                .entityList(Map.class)
                .get();
    }

    private record LeagueGame(HttpGraphQlTester owner, String id, String reds, String blues) {}

    @Test
    void disputeGameResult_clearsUnconfirmedReportAndAllowsReReport() {
        HttpGraphQlTester admin = authenticatedTester("dispute-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Dispute Org"));
        Long leagueId = Long.parseLong(createLeague(admin, orgId, "Dispute League"));
        Long seasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));
        Long redsTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Reds"));
        Long bluesTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Blues"));
        Long gameId = Long.parseLong(createScheduledGame(admin, leagueId, seasonId, redsTeamId, bluesTeamId));
        Long redsTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Reds");
        Long bluesTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Blues");

        Long firstResultId = reportWithScore(admin, gameId, redsTeamInstanceId, 90, bluesTeamInstanceId, 80);
        assert queryGameResultExists(firstResultId) : "GameResult row must exist post-report";

        admin.document("""
                        mutation { disputeGameResult(input: { gameId: "%d", note: "score wrong" }) {
                          __typename
                          ... on DisputeGameResultResponse { game { id } }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse")
                .path("disputeGameResult.game.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(gameId));
        assert !queryGameResultExists(firstResultId) : "Dispute must clear the GameResult row";

        admin.document("""
                        query { game(id: "%d") { outcome result { id } } }
                        """.formatted(gameId))
                .execute()
                .path("game.result")
                .valueIsNull()
                .path("game.outcome")
                .entity(String.class)
                .isEqualTo("SCORE_ENTERED");

        Long secondResultId = reportWithScore(admin, gameId, redsTeamInstanceId, 100, bluesTeamInstanceId, 95);
        assert secondResultId.equals(firstResultId) : "GameResult is keyed by gameId, so its id is stable";
        assert queryGameResultExists(secondResultId) : "Re-reported GameResult row must exist";
    }

    @Test
    void confirmGameResult_blocksSelfConfirmForCaptain_butAdminOverrides() {
        HttpGraphQlTester admin = authenticatedTester("self-confirm-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Self-Confirm Org"));
        Long leagueId = Long.parseLong(createLeague(admin, orgId, "Self-Confirm League"));
        Long seasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));

        HttpGraphQlTester captain = authenticatedTester("sc-captain");
        ProvisionedCaptain captainCtx = provisionLeagueMemberAsCaptain(admin, captain, leagueId, seasonId, "Reds");
        Long bluesTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Blues"));
        Long gameId = Long.parseLong(createScheduledGame(admin, leagueId, seasonId, captainCtx.teamId(), bluesTeamId));
        Long redsTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Reds");
        Long bluesTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Blues");

        reportWithScore(captain, gameId, redsTeamInstanceId, 90, bluesTeamInstanceId, 80);

        captain.document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) {
                          __typename
                          ... on SelfConfirmBlockedError { gameId userId }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("SelfConfirmBlockedError")
                .path("confirmGameResult.gameId")
                .entity(String.class)
                .isEqualTo(String.valueOf(gameId));

        admin.document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) {
                          __typename
                          ... on ConfirmGameResultResponse { result { confirmedBy { id } confirmedAt } }
                        } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse")
                .path("confirmGameResult.result.confirmedAt")
                .hasValue();
    }

    @Test
    void postConfirmReReport_failsWithAlreadyConfirmedError_andRowSurvives() {
        HttpGraphQlTester admin = authenticatedTester("race-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Race Org"));
        Long leagueId = Long.parseLong(createLeague(admin, orgId, "Race League"));
        Long seasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));

        HttpGraphQlTester reporter = authenticatedTester("race-reporter");
        ProvisionedCaptain reporterCtx = provisionLeagueMemberAsCaptain(admin, reporter, leagueId, seasonId, "Reds");
        HttpGraphQlTester confirmer = authenticatedTester("race-confirmer");
        ProvisionedCaptain confirmerCtx = provisionLeagueMemberAsCaptain(admin, confirmer, leagueId, seasonId, "Blues");

        Long gameId = Long.parseLong(
                createScheduledGame(admin, leagueId, seasonId, reporterCtx.teamId(), confirmerCtx.teamId()));
        Long redsTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Reds");
        Long bluesTeamInstanceId = findTeamInstanceIdByName(admin, gameId, "Blues");

        Long resultId = reportWithScore(reporter, gameId, redsTeamInstanceId, 90, bluesTeamInstanceId, 80);
        confirmer
                .document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        reporter.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%d",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%d", value: 50 },
                            { teamInstanceId: "%d", value: 60 }
                          ] } }
                        }) {
                          __typename
                          ... on GameResultAlreadyConfirmedError { gameId }
                        } }
                        """.formatted(gameId, redsTeamInstanceId, bluesTeamInstanceId))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError");

        assert queryGameResultExists(resultId) : "Confirmed GameResult row must survive failed re-report";
        assert queryBasketballScore(redsTeamInstanceId) == 90 : "Confirmed Reds score must not be overwritten";
        assert queryBasketballScore(bluesTeamInstanceId) == 80 : "Confirmed Blues score must not be overwritten";
    }

    @Test
    void confirmedResult_winnerTeamInstance_isDerivedFromScores() {
        HttpGraphQlTester admin = authenticatedTester("winner-derived-admin");
        provisionUser(admin);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Winner Org"), "Winner League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String gameId = fixtures.scheduleGame(
                leagueId,
                seasonId,
                fixtures.createTeam(seasonId, "Reds"),
                fixtures.createTeam(seasonId, "Blues"),
                "PUBLIC");
        String homeTi = fixtures.teamInstanceId(gameId, "Reds");
        String awayTi = fixtures.teamInstanceId(gameId, "Blues");

        fixtures.reportWithScore(admin, gameId, homeTi, 3, awayTi, 1);
        confirm(admin, gameId);

        winnerTeamInstance(admin, gameId)
                .path("game.result.winnerTeamInstance.id")
                .entity(String.class)
                .isEqualTo(homeTi);
    }

    @Test
    void gameEvents_winnerTeamInstance_followsOwnerScoreEditOnNextPush() throws InterruptedException {
        String adminSub = "winner-push-admin";
        HttpGraphQlTester admin = authenticatedTester(adminSub);
        provisionUser(admin);
        HttpGraphQlTester homeCaptain = authenticatedTester("winner-push-home");
        provisionUser(homeCaptain);
        Long homeCaptainId = getCurrentUserId(homeCaptain);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Push Org"), "Push League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, homeCaptain, homeCaptainId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, homeCaptainId), homeCaptainId);
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        String homeTi = fixtures.teamInstanceId(gameId, "Reds");
        String awayTi = fixtures.teamInstanceId(gameId, "Blues");
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        BlockingQueue<GraphQlTester.Response> pushes = new LinkedBlockingQueue<>();
        Disposable subscription = authenticatedWsTester(adminSub)
                .document("""
                        subscription {
                          gameEvents(gameId: %s) { game { result { winnerTeamInstance { id } } } }
                        }
                        """.formatted(gameId))
                .executeSubscription()
                .toFlux()
                .skip(1)
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            assertThat(savePoints(admin, gameId, homeTi, 0, awayTi, 1)).isEqualTo("SaveGameScoreResponse");
            assertThat(pushedWinner(pushes)).as("push 1").isEqualTo(awayTi);

            assertThat(savePoints(admin, gameId, homeTi, 5, awayTi, 1)).isEqualTo("SaveGameScoreResponse");
            assertThat(pushedWinner(pushes)).as("push 2").isEqualTo(homeTi);
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void seasonGames_returnsScheduledGamesPagedAndStatusFiltered() {
        HttpGraphQlTester admin = authenticatedTester("season-games-admin");
        provisionUser(admin);

        Long orgId = Long.parseLong(createOrganization(admin, "Season Games Org"));
        Long leagueId = Long.parseLong(createLeague(admin, orgId, "Season Games League"));
        Long seasonId = Long.parseLong(createSeason(admin, leagueId, "2026"));
        Long redsTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Reds"));
        Long bluesTeamId = Long.parseLong(createLeagueTeam(admin, seasonId, "Blues"));
        Long gameId = Long.parseLong(createScheduledGame(admin, leagueId, seasonId, redsTeamId, bluesTeamId));

        admin.document("""
                        query { league(idOrSlug: "%d") { currentSeason {
                          games(first: 10, sort: SCHEDULED_AT_ASC) { edges { node { id gameStatus } } }
                        } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.games.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(String.valueOf(gameId));

        admin.document("""
                        query { league(idOrSlug: "%d") { currentSeason {
                          games(first: 10, status: COMPLETE) { edges { node { id } } }
                        } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.games.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    private String createOrganization(HttpGraphQlTester tester, String name) {
        return tester.document("""
                        mutation { createOrganization(input: { name: "%s" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
    }

    private String createLeague(HttpGraphQlTester tester, Long organizationId, String name) {
        return tester.document("""
                        mutation { createLeague(input: {
                          organizationId: %d, name: "%s",
                          sportType: BASKETBALL, visibility: PUBLIC, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id } }
                        } }
                        """.formatted(organizationId, name))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();
    }

    private String createSeason(HttpGraphQlTester tester, Long leagueId, String name) {
        return tester.document("""
                        mutation { createSeason(input: { leagueId: %d, name: "%s" }) {
                          ... on CreateSeasonResponse { season { id } }
                        } }
                        """.formatted(leagueId, name))
                .execute()
                .path("createSeason.season.id")
                .entity(String.class)
                .get();
    }

    private String createLeagueTeam(HttpGraphQlTester tester, Long seasonId, String name) {
        return tester.document("""
                        mutation { createLeagueTeam(input: { seasonId: "%d", name: "%s" }) {
                          ... on CreateLeagueTeamResponse { team { id } }
                        } }
                        """.formatted(seasonId, name))
                .execute()
                .path("createLeagueTeam.team.id")
                .entity(String.class)
                .get();
    }

    private String createScheduledGame(
            HttpGraphQlTester admin, Long leagueId, Long seasonId, Long homeTeamId, Long awayTeamId) {
        return admin.document("""
                        mutation { createScheduledGame(input: {
                          leagueId: "%d", seasonId: "%d",
                          homeTeamId: "%d", awayTeamId: "%d",
                          startDate: "2026-06-01T18:00:00Z"
                        }) {
                          __typename
                          ... on CreateScheduledGameResponse { game { id } }
                        } }
                        """.formatted(leagueId, seasonId, homeTeamId, awayTeamId))
                .execute()
                .path("createScheduledGame.game.id")
                .entity(String.class)
                .get();
    }

    private ProvisionedCaptain provisionLeagueMemberAsCaptain(
            HttpGraphQlTester admin, HttpGraphQlTester member, Long leagueId, Long seasonId, String teamName) {
        provisionUser(member);
        Long memberUserId = getCurrentUserId(member);

        String invitationId = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %d },
                          recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(leagueId, memberUserId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        member.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) { __typename } }
                        """.formatted(invitationId)).execute();

        Long leaguePlayerId = queryLeaguePlayerId(leagueId, memberUserId);
        assert leaguePlayerId != null : "LeaguePlayer must exist after accept; userId=" + memberUserId;

        Long teamId = Long.parseLong(createLeagueTeam(admin, seasonId, teamName));
        admin.document("""
                        mutation { addLeaguePlayerToTeam(input: { teamId: "%d", playerId: "%d" }) {
                          __typename
                        } }
                        """.formatted(teamId, leaguePlayerId))
                .execute()
                .path("addLeaguePlayerToTeam.__typename")
                .entity(String.class)
                .isEqualTo("AddLeaguePlayerToTeamResponse");
        admin.document("""
                        mutation { setLeagueTeamCaptain(input: { teamId: "%d", captainUserId: "%d" }) {
                          __typename
                        } }
                        """.formatted(teamId, memberUserId))
                .execute()
                .path("setLeagueTeamCaptain.__typename")
                .entity(String.class)
                .isEqualTo("SetLeagueTeamCaptainResponse");

        return new ProvisionedCaptain(memberUserId, teamId, leaguePlayerId);
    }

    private Long findTeamInstanceIdByName(HttpGraphQlTester admin, Long gameId, String teamName) {
        List<String> matches = admin.document("""
                        query { game(id: "%d") { participants(first: 10) { edges { node {
                          id ... on TeamInstance { name }
                        } } } } }
                        """.formatted(gameId))
                .execute()
                .path("game.participants.edges[?(@.node.name == '%s')].node.id".formatted(teamName))
                .entityList(String.class)
                .get();
        assert matches.size() == 1 : "Expected exactly one TeamInstance named " + teamName + ", got " + matches;
        return Long.parseLong(matches.get(0));
    }

    private Long reportWithScore(
            HttpGraphQlTester tester,
            Long gameId,
            Long homeTeamInstanceId,
            int homeScore,
            Long awayTeamInstanceId,
            int awayScore) {
        return Long.parseLong(
                tester.document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%d",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%d", value: %d },
                            { teamInstanceId: "%d", value: %d }
                          ] } }
                        }) {
                          __typename
                          ... on ReportGameResultResponse { result { id } }
                        } }
                        """.formatted(gameId, homeTeamInstanceId, homeScore, awayTeamInstanceId, awayScore))
                        .execute()
                        .path("reportGameResultWithScore.__typename")
                        .entity(String.class)
                        .isEqualTo("ReportGameResultResponse")
                        .path("reportGameResultWithScore.result.id")
                        .entity(String.class)
                        .get());
    }

    private void confirm(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
    }

    private GraphQlTester.Response winnerTeamInstance(HttpGraphQlTester tester, String gameId) {
        return tester.document("""
                        query { game(id: "%s") { result { id winnerTeamInstance { id } } } }
                        """.formatted(gameId)).execute();
    }

    private String pushedWinner(BlockingQueue<GraphQlTester.Response> pushes) throws InterruptedException {
        GraphQlTester.Response push = pushes.poll(PUSH_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertThat(push).as("subscription push").isNotNull();
        return push.path("gameEvents.game.result.winnerTeamInstance.id")
                .entity(String.class)
                .get();
    }

    private Long queryLeaguePlayerId(Long leagueId, Long userId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT id FROM league_player WHERE league_id = ? AND user_id = ?")) {
                stmt.setLong(1, leagueId);
                stmt.setLong(2, userId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getLong(1);
                }
            }
        });
    }

    private boolean queryGameResultExists(Long resultId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT 1 FROM game_result WHERE id = ?")) {
                stmt.setLong(1, resultId);
                try (var rs = stmt.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    private int queryBasketballScore(Long teamInstanceId) {
        Long value = runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT points FROM points_score WHERE team_instance_id = ?")) {
                stmt.setLong(1, teamInstanceId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getLong(1);
                }
            }
        });
        assertThat(value).as("points_score row").isNotNull();
        return value.intValue();
    }

    private long pointsScoreRows(Long gameId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT COUNT(*) FROM points_score ps"
                    + " JOIN team_instance ti ON ps.team_instance_id = ti.id"
                    + " WHERE ti.game_id = ?")) {
                stmt.setLong(1, gameId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection conn) throws SQLException;
    }

    private <T> T runInSession(SqlWork<T> work) {
        try (StatelessSession session = emf.unwrap(SessionFactory.class).openStatelessSession()) {
            AtomicReference<T> result = new AtomicReference<>();
            session.doWork(conn -> result.set(work.run(conn)));
            return result.get();
        }
    }

    private record ProvisionedCaptain(Long userId, Long teamId, Long leaguePlayerId) {}
}
