package com.wilton.playground.integration;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import reactor.core.Disposable;

/**
 * Integration coverage for PR 7: report → confirm → standings flow, forfeit-bypass writes,
 * dispute of an unconfirmed report, the captain self-confirm guard, and the post-confirm re-report guard
 * (regression for {@code 966a6dc}).
 */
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

        // Admin forfeits to Reds. The bypass path writes a GameResult with the admin as both
        // reporter and confirmer; no score rows are written on either team's metadata.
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

        // GameResult bypassed GameOutcomeService — basketball_team_metadata.score is still 0
        // (rows exist with default value, but no score was written).
        long maxScore = queryMaxBasketballScoreForGame(gameId);
        assert maxScore == 0L : "Forfeit must not write scores; max basketball score: " + maxScore;

        // Standings: Reds 1-0, Blues 0-1.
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
        // The user-visible journey: admin schedules a game between two captained teams, the
        // home captain reports a final score atomically (reportGameResultWithScore writes the
        // basketball metadata + the GameResult row), the away captain confirms, and the result
        // appears in standings as a confirmed win for the home team.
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

        // Rick reports the score atomically (Reds 90, Blues 80).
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

        // outcome flipped to REPORTED_AWAITING_CONFIRM and basketball scores landed.
        admin.document("""
                        query { game(id: "%d") { outcome } }
                        """.formatted(gameId))
                .execute()
                .path("game.outcome")
                .entity(String.class)
                .isEqualTo("REPORTED_AWAITING_CONFIRM");
        assert queryBasketballScore(redsTeamInstanceId) == 90 : "Reds score should be 90";
        assert queryBasketballScore(bluesTeamInstanceId) == 80 : "Blues score should be 80";

        // Morty (opposing captain) confirms.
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

        // outcome is now CONFIRMED, and standings reflect Reds 1-0, Blues 0-1.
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
    void ownerEditFlipsWinnerAfterConfirm_flipsStandings_tieRemovesGame() {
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
        fixtures.createTeam(seasonId, "Greens"); // never plays: must still be listed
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

        // Confirmed 3-1: Reds 1-0 (rank 1), Blues 0-1 (rank 2), idle Greens 0-0 (rank 3, null winPct).
        assertThat(standings(owner, leagueId))
                .containsExactly("Reds:1:1:0:1:1.0", "Blues:2:0:1:1:0.0", "Greens:3:0:0:0:null");

        // The owner corrects Reds to 0 after confirmation: standings follow the current scores.
        setBasketballScore(owner, redsTi, 0);
        assertThat(standings(owner, leagueId))
                .containsExactly("Blues:1:1:0:1:1.0", "Reds:2:0:1:1:0.0", "Greens:3:0:0:0:null");

        // A corrected tie has no winner: the game drops out of standings.
        setBasketballScore(owner, redsTi, 1);
        assertThat(standings(owner, leagueId))
                .containsExactly("Blues:1:0:0:0:null", "Greens:1:0:0:0:null", "Reds:1:0:0:0:null");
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

    private void setBasketballScore(HttpGraphQlTester editor, String teamInstanceId, int score) {
        editor.document("""
                        mutation {
                          updateGameParticipant(input: { teamInstance: {
                            id: %s, metadata: { basketball: { score: %d } }
                          }}) { __typename }
                        }
                        """.formatted(teamInstanceId, score))
                .execute()
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");
    }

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

        // Admin reports 90-80; the report stays unconfirmed.
        Long firstResultId = reportWithScore(admin, gameId, redsTeamInstanceId, 90, bluesTeamInstanceId, 80);
        assert queryGameResultExists(firstResultId) : "GameResult row must exist post-report";

        // Dispute — clears the unconfirmed report.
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

        // Game.result is now null, outcome rolled back.
        admin.document("""
                        query { game(id: "%d") { outcome result { id } } }
                        """.formatted(gameId))
                .execute()
                .path("game.result")
                .valueIsNull()
                .path("game.outcome")
                .entity(String.class)
                .isEqualTo("SCORE_ENTERED");

        // Re-report works. GameResult is 1:1 with Game and shares its PK, so the re-created row
        // reuses the same id — the hard delete + fresh report is proven by the row vanishing above
        // (post-dispute) and existing again here.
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

        // Captain reports.
        reportWithScore(captain, gameId, redsTeamInstanceId, 90, bluesTeamInstanceId, 80);

        // Same captain attempts to confirm — service-layer guard returns SelfConfirmBlockedError
        // (captain == reporter && !admin).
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

        // Admin override — same row, now confirmed.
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
        // Regression for 966a6dc: the locking fix in confirm() ensures a re-report attempt that
        // races with a confirm cannot silently wipe the now-confirmed row. The unit test (with
        // InOrder verification on findWithLockById) covers the lock semantics; this test pins
        // the user-visible behaviour — the post-confirm guard returns the typed error variant
        // and the GameResult row survives.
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

        // Reporter (captain) reports + opposing captain confirms.
        Long resultId = reportWithScore(reporter, gameId, redsTeamInstanceId, 90, bluesTeamInstanceId, 80);
        confirmer
                .document("""
                        mutation { confirmGameResult(input: { gameId: "%d" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        // Reporter now attempts to re-report — pre-fix this path silently wiped the confirmed
        // row. Post-fix it must short-circuit with GameResultAlreadyConfirmedError.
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

        // Confirmed row is intact — same id, still confirmed, original 90-80 score preserved.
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
    void ownerEditsConfirmedGameToTie_winnerTeamInstanceNull() {
        HttpGraphQlTester admin = authenticatedTester("winner-tie-admin");
        provisionUser(admin);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Tie Org"), "Tie League", "PUBLIC");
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

        setTeamScore(admin, homeTi, 1);

        winnerTeamInstance(admin, gameId)
                .path("game.result.id")
                .hasValue()
                .path("game.result.winnerTeamInstance")
                .valueIsNull();
    }

    @Test
    void gameEvents_winnerTeamInstance_followsOwnerScoreEditOnNextPush() throws InterruptedException {
        // Unconfirmed report, so this does not depend on the confirm-time FINALIZED lock: the owner edits the
        // score and the winner must flip on the next GameScoreUpdatedEvent push. A record-keyed DataLoader cache
        // (O6) would serve push 1's winner on push 2.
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
                .subscribe(pushes::add);
        try {
            Thread.sleep(SUBSCRIPTION_SETUP_MILLIS);

            setTeamScore(admin, homeTi, 0);
            assertThat(pushedWinner(pushes)).as("push 1").isEqualTo(awayTi);

            setTeamScore(admin, homeTi, 5);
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

        // Season.games now returns the scheduled game (was an empty stub before this followup).
        admin.document("""
                        query { league(idOrSlug: "%d") { currentSeason {
                          games(first: 10, sort: SCHEDULED_AT_ASC) { edges { node { id gameStatus } } }
                        } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.currentSeason.games.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(String.valueOf(gameId));

        // The status filter narrows by game status: the SCHEDULED game is excluded when asking for
        // COMPLETE.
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

    // -------------------------------------------------------------------------
    // Helpers — GraphQL seeds
    // -------------------------------------------------------------------------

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

    /**
     * Provisions a real-user LeaguePlayer + LeagueMembership for {@code member} via the
     * invitation-accept facade, creates a fresh LeagueTeam owned by {@code admin}, rosters the
     * member onto the team, and stamps them as the team captain. The returned record carries
     * the captain's user id, the team id, and the LeaguePlayer id so callers can chain further
     * setup (e.g. scheduling a game between two captained teams).
     */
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

    /** Edits one team's BASKETBALL score through the generic participant mutation (owner path). */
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

    // -------------------------------------------------------------------------
    // Helpers — raw SQL assertions
    // -------------------------------------------------------------------------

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
            try (var stmt =
                    conn.prepareStatement("SELECT score FROM basketball_team_metadata WHERE team_instance_id = ?")) {
                stmt.setLong(1, teamInstanceId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getLong(1);
                }
            }
        });
        assert value != null : "basketball_team_metadata row missing for teamInstance=" + teamInstanceId;
        return value.intValue();
    }

    private long queryMaxBasketballScoreForGame(Long gameId) {
        Long value = runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT COALESCE(MAX(btm.score), 0) FROM basketball_team_metadata btm"
                    + " JOIN team_instance ti ON btm.team_instance_id = ti.id"
                    + " WHERE ti.game_id = ?")) {
                stmt.setLong(1, gameId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
        return value == null ? 0L : value;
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
