package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * I2: the league flags of {@code Game.viewerCan}. Each flag is one memoised Cerbos batch ANDed with the same
 * {@code GameResultStateRules} the mutations enforce, so every flag-true fixture is followed by its mutation
 * succeeding. Runs against the real Cerbos policies; the captain and league-admin cases depend on the batch call
 * carrying the principal attributes.
 */
class LeagueGameViewerCanIntegrationTest extends AbstractIntegrationTest {

    private record Flags(
            boolean reportResult,
            boolean confirmResult,
            boolean disputeResult,
            boolean voidResult,
            boolean reschedule,
            boolean forfeit) {}

    private static final Flags NONE = new Flags(false, false, false, false, false, false);

    @MockitoSpyBean
    private LeaguePermissionContext permissionContext;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;

    private String leagueId;
    private String seasonId;
    private String gameId;
    private String homeTi;
    private String awayTi;

    @BeforeEach
    void setUp() {
        owner = provisionedTester("vc-owner");
        homeCaptain = provisionedTester("vc-home-captain");
        awayCaptain = provisionedTester("vc-away-captain");
        stranger = provisionedTester("vc-stranger");
        fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("ViewerCan Org");
        leagueId = fixtures.createLeague(orgId, "ViewerCan League", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        gameId = seedGame(leagueId, seasonId);
    }

    @Test
    void homeCaptain_scheduledGame_reportTrue_confirmFalse() {
        assertThat(flags(homeCaptain, gameId)).isEqualTo(new Flags(true, false, false, false, false, false));
    }

    @Test
    void awayCaptain_afterHomeReport_confirmAndDisputeTrue_reportFalse() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        assertThat(flags(awayCaptain, gameId)).isEqualTo(new Flags(false, true, true, false, false, false));
    }

    @Test
    void reporterCaptain_cannotConfirmOwnReport_flagFalse() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        assertThat(flags(homeCaptain, gameId)).isEqualTo(new Flags(false, false, true, false, false, false));
        confirm(homeCaptain)
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("SelfConfirmBlockedError");
    }

    @Test
    void reporterWhoIsLeagueAdmin_canConfirmOwnReport_flagTrue() {
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, 1);

        assertThat(flags(owner, gameId).confirmResult()).isTrue();
        confirm(owner).path("confirmGameResult.__typename").entity(String.class).isEqualTo("ConfirmGameResultResponse");
    }

    @Test
    void reportedWithoutAWinner_confirmFalse_andConfirmReturnsScoreNotEntered() {
        // Scores stay editable between report and confirm. A tie derives no winner, which confirm rejects, so the
        // flag must not promise it.
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 2, awayTi, 1);
        owner.document("""
                        mutation { updateGameParticipant(input: { teamInstance: {
                          id: %s, metadata: { basketball: { score: 2 } }
                        } }) { __typename } }
                        """.formatted(awayTi))
                .execute()
                .path("updateGameParticipant.__typename")
                .entity(String.class)
                .isEqualTo("UpdateGameParticipantResponse");

        assertThat(flags(awayCaptain, gameId).confirmResult()).isFalse();
        confirm(awayCaptain)
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ScoreNotEnteredError");
    }

    @Test
    void leagueAdmin_confirmedGame_voidTrue_disputeFalse_forfeitFalse_rescheduleFalse() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        confirm(awayCaptain)
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        assertThat(flags(owner, gameId)).isEqualTo(new Flags(false, false, false, true, false, false));
    }

    @Test
    void leagueAdmin_scheduledGame_rescheduleAndForfeitTrue() {
        assertThat(flags(owner, gameId)).isEqualTo(new Flags(true, false, false, false, true, true));
    }

    @Test
    void strangerOnUnlistedLeague_allLeagueFlagsFalse() {
        String unlistedLeagueId =
                fixtures.createLeague(fixtures.createOrganization("Hidden Org"), "Hidden", "UNLISTED");
        String unlistedGameId = seedGame(unlistedLeagueId, fixtures.createSeason(unlistedLeagueId));

        assertThat(flags(stranger, unlistedGameId)).isEqualTo(NONE);
        assertThat(flags(graphQlTester, unlistedGameId)).isEqualTo(NONE);
    }

    @Test
    void anonymousOnPublicLeague_allLeagueFlagsFalse() {
        assertThat(flags(graphQlTester, gameId)).isEqualTo(NONE);
    }

    @Test
    void strangerOnPublicLeague_allLeagueFlagsFalse() {
        assertThat(flags(stranger, gameId)).isEqualTo(NONE);
    }

    @Test
    void casualGame_allLeagueFlagsFalse() {
        String casualGameId = createTennisSinglesGameAndGetId(owner);

        assertThat(flags(owner, casualGameId)).isEqualTo(NONE);
    }

    @Test
    void ownerFinalizedLeagueGame_reportFalse_andReportReturnsGameNotReportable() {
        startEndAndFinalize(gameId);

        assertThat(flags(homeCaptain, gameId).reportResult()).isFalse();
        assertThat(flags(owner, gameId)).isEqualTo(NONE);
        homeCaptain
                .document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 3 },
                            { teamInstanceId: "%s", value: 1 }
                          ] } }
                        }) { __typename ... on GameNotReportableError { gameStatus } } }
                        """.formatted(gameId, homeTi, awayTi))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("reportGameResultWithScore.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    @Test
    void privateLeagueGame_memberOffBothRosters_allFlagsFalse_andReportReturnsGameNotFound() {
        String privateLeagueId =
                fixtures.createLeague(fixtures.createOrganization("Private Game Org"), "Private Game League", "PUBLIC");
        String privateSeasonId = fixtures.createSeason(privateLeagueId);
        String privateGameId = seedGame(privateLeagueId, privateSeasonId, "PRIVATE");
        HttpGraphQlTester plainMember = provisionedTester("vc-plain-member");
        fixtures.addMember(privateLeagueId, plainMember, getCurrentUserId(plainMember));

        // The member reaches the PRIVATE game through Season.games, which does not filter by game:read.
        plainMember
                .document(seasonGamesQuery(privateLeagueId))
                .execute()
                .path("league.seasons.edges[0].node.games.edges[0].node.viewerCan")
                .entity(Map.class)
                .isEqualTo(Map.of(
                        "reportResult", false,
                        "confirmResult", false,
                        "disputeResult", false,
                        "voidResult", false,
                        "reschedule", false,
                        "forfeit", false));
        plainMember
                .document("""
                        mutation { reportGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(privateGameId))
                .execute()
                .path("reportGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError");

        // A rostered captain reads the same game and keeps the flag.
        homeCaptain
                .document(seasonGamesQuery(privateLeagueId))
                .execute()
                .path("league.seasons.edges[0].node.games.edges[0].node.viewerCan.reportResult")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void archivedLeague_leagueAdmin_allSixFlagsFalse_onAScheduledGame() {
        useAPastGame();
        archiveLeague();

        assertThat(flags(owner, gameId)).isEqualTo(NONE);
    }

    @Test
    void archivedLeague_homeCaptain_reportFalse() {
        useAPastGame();
        archiveLeague();

        assertThat(flags(homeCaptain, gameId).reportResult()).isFalse();
    }

    @Test
    void archivedLeague_member_reportFalse() {
        useAPastGame();
        HttpGraphQlTester plainMember = provisionedTester("vc-archived-member");
        fixtures.addMember(leagueId, plainMember, getCurrentUserId(plainMember));
        // Any member may report (F18), so the flag is true until the archive.
        assertThat(flags(plainMember, gameId).reportResult()).isTrue();

        archiveLeague();

        assertThat(flags(plainMember, gameId).reportResult()).isFalse();
    }

    @Test
    void allSixFlagsSelected_costOneCerbosBatch() {
        Mockito.clearInvocations(permissionContext);

        homeCaptain
                .document("""
                        query { game(id: "%s") { viewerCan {
                          reportResult confirmResult disputeResult voidResult reschedule forfeit
                        } } }
                        """.formatted(gameId))
                .execute()
                .path("game.viewerCan.reportResult")
                .entity(Boolean.class)
                .isEqualTo(true);

        // The league read check (readableLeagueIds) is its own memoised batch; the capability batch is the one that
        // carries game_result resources.
        verify(permissionContext, times(1))
                .isAllowedMany(
                        any(),
                        argThat(requests -> requests.stream()
                                .anyMatch(request -> "game_result"
                                        .equals(request.getResource().getKind()))));
    }

    @Test
    void viewerCanReportResultField_removed() {
        homeCaptain
                .document("query { game(id: \"%s\") { viewerCanReportResult } }".formatted(gameId))
                .execute()
                .errors()
                .expect(error ->
                        error.getMessage() != null && error.getMessage().contains("FieldUndefined"))
                .verify();
    }

    @Test
    void viewerCanConfirmResultField_removed() {
        homeCaptain
                .document("query { game(id: \"%s\") { viewerCanConfirmResult } }".formatted(gameId))
                .execute()
                .errors()
                .expect(error ->
                        error.getMessage() != null && error.getMessage().contains("FieldUndefined"))
                .verify();
    }

    // -------------------------------------------------------------------------
    // Parity: a true flag means the mutation does not return an authorization or state error.
    // -------------------------------------------------------------------------

    @Test
    void parity_reportResultTrue_reportSucceeds() {
        assertThat(flags(homeCaptain, gameId).reportResult()).isTrue();

        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
    }

    @Test
    void parity_confirmResultTrue_confirmSucceeds() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        assertThat(flags(awayCaptain, gameId).confirmResult()).isTrue();

        confirm(awayCaptain)
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
    }

    @Test
    void parity_disputeResultTrue_disputeSucceeds() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        assertThat(flags(awayCaptain, gameId).disputeResult()).isTrue();

        awayCaptain
                .document("""
                        mutation { disputeGameResult(input: { gameId: "%s", note: "wrong" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse");
    }

    @Test
    void parity_voidResultTrue_voidSucceeds() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        confirm(awayCaptain)
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
        assertThat(flags(owner, gameId).voidResult()).isTrue();

        owner.document("""
                        mutation { voidGameResult(input: { gameId: "%s", reason: "scorer mistake" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("VoidGameResultResponse");
    }

    @Test
    void parity_rescheduleTrue_rescheduleSucceeds() {
        assertThat(flags(owner, gameId).reschedule()).isTrue();

        owner.document("""
                        mutation { rescheduleGame(input: { gameId: "%s", newStartDate: "%s" }) { __typename } }
                        """.formatted(
                                gameId, Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))
                .execute()
                .path("rescheduleGame.__typename")
                .entity(String.class)
                .isEqualTo("RescheduleGameResponse");
    }

    @Test
    void parity_forfeitTrue_forfeitSucceeds() {
        assertThat(flags(owner, gameId).forfeit()).isTrue();

        owner.document("""
                        mutation { forfeitGame(input: { gameId: "%s", winnerTeamInstanceId: "%s" }) { __typename } }
                        """.formatted(gameId, homeTi))
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("ForfeitGameResponse");
    }

    @Test
    void parity_archivedLeague_reportResultFalse_andReportReturnsLeagueArchivedError() {
        useAPastGame();
        archiveLeague();

        assertThat(flags(homeCaptain, gameId).reportResult()).isFalse();
        homeCaptain
                .document("""
                        mutation { reportGameResultWithScore(input: {
                          gameId: "%s",
                          scores: { basketball: { teamScores: [
                            { teamInstanceId: "%s", value: 3 },
                            { teamInstanceId: "%s", value: 1 }
                          ] } }
                        }) { __typename ... on LeagueArchivedError { leagueId } } }
                        """.formatted(gameId, homeTi, awayTi))
                .execute()
                .path("reportGameResultWithScore.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("reportGameResultWithScore.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Flags flags(GraphQlTester tester, String forGameId) {
        GraphQlTester.Response response =
                tester.document("""
                        query { game(id: "%s") { viewerCan {
                          reportResult confirmResult disputeResult voidResult reschedule forfeit
                        } } }
                        """.formatted(forGameId)).execute();
        return new Flags(
                flag(response, "reportResult"),
                flag(response, "confirmResult"),
                flag(response, "disputeResult"),
                flag(response, "voidResult"),
                flag(response, "reschedule"),
                flag(response, "forfeit"));
    }

    private static String seasonGamesQuery(String forLeagueId) {
        return """
                query { league(idOrSlug: "%s") { seasons(first: 1) { edges { node { games(first: 5) { edges { node {
                  viewerCan { reportResult confirmResult disputeResult voidResult reschedule forfeit }
                } } } } } } } }
                """.formatted(forLeagueId);
    }

    private static boolean flag(GraphQlTester.Response response, String field) {
        return response.path("game.viewerCan." + field).entity(Boolean.class).get();
    }

    private GraphQlTester.Response confirm(HttpGraphQlTester captain) {
        return captain.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId)).execute();
    }

    /**
     * Points {@code leagueId}, {@code seasonId} and {@code gameId} at a league of their own whose one game started a
     * day ago. The archive cancels only upcoming games, so this game stays SCHEDULED: its flags are then false
     * because the league is archived, not because the game was cancelled.
     */
    private void useAPastGame() {
        leagueId = fixtures.createLeague(fixtures.createOrganization("Past Game Org"), "Past Game League", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        gameId = seedGame(
                leagueId,
                seasonId,
                "PUBLIC",
                Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    /** Archives {@code leagueId} and checks that {@code gameId} is still SCHEDULED afterwards. */
    private void archiveLeague() {
        owner.document("""
                        mutation { archiveLeague(leagueId: "%s") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
        owner.document("query { game(id: \"%s\") { gameStatus } }".formatted(gameId))
                .execute()
                .path("game.gameStatus")
                .entity(String.class)
                .isEqualTo("SCHEDULED");
    }

    private void startEndAndFinalize(String forGameId) {
        owner.document("""
                        mutation { startGame(input: { id: %s }) { ... on StartGameResponse { game { id } } } }
                        """.formatted(forGameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
        owner.document("""
                        mutation { endGame(input: { id: %s }) { ... on EndGameResponse { game { id } } } }
                        """.formatted(forGameId))
                .execute()
                .path("endGame.game.id")
                .hasValue();
        owner.document("""
                        mutation {
                          finalizeGameResults(input: { id: %s }) {
                            ... on FinalizeGameResultsResponse { game { gameStatus } }
                          }
                        }
                        """.formatted(forGameId))
                .execute()
                .path("finalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
    }

    /**
     * Two teams captained by homeCaptain and awayCaptain, and a scheduled game between them in {@code forLeagueId};
     * sets {@code homeTi} / {@code awayTi} to that game's team instances.
     */
    private String seedGame(String forLeagueId, String forSeasonId) {
        return seedGame(forLeagueId, forSeasonId, "PUBLIC");
    }

    private String seedGame(String forLeagueId, String forSeasonId, String visibility) {
        return seedGame(
                forLeagueId,
                forSeasonId,
                visibility,
                Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    private String seedGame(String forLeagueId, String forSeasonId, String visibility, Instant start) {
        Long homeId = getCurrentUserId(homeCaptain);
        Long awayId = getCurrentUserId(awayCaptain);
        String redsId = fixtures.createTeam(forSeasonId, "Reds");
        String bluesId = fixtures.createTeam(forSeasonId, "Blues");
        fixtures.addMember(forLeagueId, homeCaptain, homeId);
        fixtures.addMember(forLeagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(forLeagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(forLeagueId, awayId), awayId);
        String seeded = fixtures.scheduleGame(forLeagueId, forSeasonId, redsId, bluesId, visibility, start);
        homeTi = fixtures.teamInstanceId(seeded, "Reds");
        awayTi = fixtures.teamInstanceId(seeded, "Blues");
        return seeded;
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
