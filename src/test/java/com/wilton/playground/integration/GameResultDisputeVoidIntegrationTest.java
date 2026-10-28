package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * I11: disputing rejects an UNCONFIRMED report. Captains of either team and league admins may do it, it is audited,
 * and a confirmed, forfeited, cancelled or owner-finalized game cannot be disputed.
 */
class GameResultDisputeVoidIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long homeId;
    private Long awayId;
    private LeagueTestFixtures fixtures;

    private String leagueId;
    private String gameId;
    private String homeTi;
    private String awayTi;

    @BeforeEach
    void setUp() {
        owner = provisionedTester("rd-owner");
        homeCaptain = provisionedTester("rd-home-captain");
        awayCaptain = provisionedTester("rd-away-captain");
        member = provisionedTester("rd-member");
        stranger = provisionedTester("rd-stranger");
        homeId = getCurrentUserId(homeCaptain);
        awayId = getCurrentUserId(awayCaptain);
        fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("Dispute Org");
        leagueId = fixtures.createLeague(orgId, "Dispute League", "PUBLIC");
        gameId = seedGame(leagueId);
    }

    @Test
    void captain_disputesUnconfirmedReport_rowCleared_auditWritten_reReportWorks() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        dispute(
                        awayCaptain,
                        gameId,
                        "\"score was wrong\"",
                        "... on DisputeGameResultResponse { game { id result { id } } }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse")
                .path("disputeGameResult.game.id")
                .entity(String.class)
                .isEqualTo(gameId)
                .path("disputeGameResult.game.result")
                .valueIsNull();

        assertThat(resultRows(gameId)).as("game_result rows after dispute").isZero();
        assertThat(jdbcTemplate.queryForList(
                        "select action, actor_id, reason, snapshot ->> 'reportedById' as reported_by,"
                                + " snapshot ->> 'winnerTeamInstanceId' as winner,"
                                + " winner_team_instance_id from game_result_audit where game_id = ?",
                        Long.valueOf(gameId)))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row).containsEntry("action", "DISPUTE").containsEntry("reason", "score was wrong");
                    assertThat(row.get("actor_id")).isEqualTo(awayId);
                    assertThat(row.get("reported_by")).isEqualTo(String.valueOf(homeId));
                    assertThat(row.get("winner")).isEqualTo(homeTi);
                    assertThat(row.get("winner_team_instance_id")).isEqualTo(Long.valueOf(homeTi));
                });

        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 5, awayTi, 2);
        assertThat(resultRows(gameId)).as("game_result rows after re-report").isOne();
    }

    @Test
    void reporterCaptain_canDisputeOwnReport_withoutNote() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        dispute(homeCaptain, gameId, "null", "")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse");
        assertThat(jdbcTemplate.queryForObject(
                        "select reason from game_result_audit where game_id = ?", String.class, Long.valueOf(gameId)))
                .isNull();
    }

    @Test
    void leagueAdmin_disputes() {
        HttpGraphQlTester coAdmin = provisionedTester("rd-co-admin");
        Long coAdminId = getCurrentUserId(coAdmin);
        fixtures.addMember(leagueId, coAdmin, coAdminId);
        fixtures.promoteToAdmin(leagueId, coAdminId);
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        dispute(coAdmin, gameId, "\"admin review\"", "")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("DisputeGameResultResponse");
        assertThat(resultRows(gameId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "select actor_id from game_result_audit where game_id = ?", Long.class, Long.valueOf(gameId)))
                .isEqualTo(coAdminId);
    }

    @Test
    void plainLeagueMember_getsInsufficientLeagueRoleError() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        Long memberId = getCurrentUserId(member);
        fixtures.addMember(leagueId, member, memberId);

        dispute(member, gameId, "\"nope\"", "... on InsufficientLeagueRoleError { leagueId }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("disputeGameResult.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
        assertThat(resultRows(gameId)).as("report survives a denied dispute").isOne();
        assertThat(auditRows(gameId)).isZero();
    }

    @Test
    void removedCaptain_getsInsufficientLeagueRoleError() {
        fixtures.reportWithScore(awayCaptain, gameId, homeTi, 3, awayTi, 1);
        fixtures.removeMember(leagueId, homeId);

        dispute(homeCaptain, gameId, "\"gone\"", "")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
        assertThat(resultRows(gameId)).isOne();
    }

    @Test
    void confirmedResult_disputeReturnsAlreadyConfirmed_rowSurvives() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        awayCaptain
                .document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");

        dispute(awayCaptain, gameId, "\"too late\"", "... on GameResultAlreadyConfirmedError { gameId }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultAlreadyConfirmedError")
                .path("disputeGameResult.gameId")
                .entity(String.class)
                .isEqualTo(gameId);
        assertThat(resultRows(gameId)).isOne();
        assertThat(auditRows(gameId)).isZero();
    }

    @Test
    void noReport_disputeReturnsNotReported() {
        dispute(awayCaptain, gameId, "null", "")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameResultNotReportedError");
    }

    @Test
    void forfeitedGame_disputeReturnsGameNotReportable() {
        owner.document("""
                        mutation { forfeitGame(input: { gameId: "%s", winnerTeamInstanceId: "%s" }) { __typename } }
                        """.formatted(gameId, homeTi))
                .execute()
                .path("forfeitGame.__typename")
                .entity(String.class)
                .isEqualTo("ForfeitGameResponse");

        dispute(awayCaptain, gameId, "null", "... on GameNotReportableError { gameStatus }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("disputeGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FORFEITED");
        assertThat(resultRows(gameId)).isOne();
    }

    @Test
    void cancelledGame_unconfirmedReport_disputeReturnsGameNotReportable() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        owner.document("""
                        mutation { cancelGame(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("cancelGame.__typename")
                .entity(String.class)
                .isEqualTo("CancelGameResponse");

        dispute(awayCaptain, gameId, "null", "... on GameNotReportableError { gameStatus }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("disputeGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("CANCELLED");
        assertThat(auditRows(gameId)).isZero();
    }

    @Test
    void ownerFinalizedGame_unconfirmedReport_disputeReturnsGameNotReportable() {
        // Agrees with GameResultStateRules.canDispute == false for FINALIZED, so the mutation and the viewer flag
        // never disagree.
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        for (String step : new String[] {"startGame", "endGame", "finalizeGameResults"}) {
            owner.document("""
                            mutation { %s(input: { id: %s }) { __typename } }
                            """.formatted(step, gameId))
                    .execute()
                    .path(step + ".__typename")
                    .hasValue();
        }

        dispute(awayCaptain, gameId, "null", "... on GameNotReportableError { gameStatus }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotReportableError")
                .path("disputeGameResult.gameStatus")
                .entity(String.class)
                .isEqualTo("FINALIZED");
        assertThat(resultRows(gameId)).isOne();
        assertThat(auditRows(gameId)).isZero();
    }

    @Test
    void strangerOnUnlistedLeague_getsGameNotFoundError() {
        String unlistedLeagueId =
                fixtures.createLeague(fixtures.createOrganization("Hidden Org"), "Hidden", "UNLISTED");
        String unlistedGameId = seedGame(unlistedLeagueId);
        fixtures.reportWithScore(owner, unlistedGameId, homeTi, 3, awayTi, 1);

        dispute(stranger, unlistedGameId, "null", "... on GameNotFoundError { gameId }")
                .path("disputeGameResult.__typename")
                .entity(String.class)
                .isEqualTo("GameNotFoundError")
                .path("disputeGameResult.gameId")
                .entity(String.class)
                .isEqualTo(unlistedGameId);
        assertThat(resultRows(unlistedGameId)).isOne();
    }

    @Test
    void noteOver1000Chars_isTopLevelBadRequest() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        dispute(awayCaptain, gameId, "\"" + "n".repeat(1001) + "\"", "")
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "BAD_REQUEST".equals(error.getErrorType().toString()))
                .verify()
                .path("disputeGameResult")
                .pathDoesNotExist();
        assertThat(resultRows(gameId)).isOne();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Two teams captained by homeCaptain and awayCaptain, and a scheduled game in {@code forLeagueId}; sets
     * {@code homeTi} / {@code awayTi} to that game's team instances.
     */
    private String seedGame(String forLeagueId) {
        String seasonId = fixtures.createSeason(forLeagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(forLeagueId, homeCaptain, homeId);
        fixtures.addMember(forLeagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(forLeagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(forLeagueId, awayId), awayId);
        String seeded = fixtures.scheduleGame(forLeagueId, seasonId, redsId, bluesId, "PUBLIC");
        homeTi = fixtures.teamInstanceId(seeded, "Reds");
        awayTi = fixtures.teamInstanceId(seeded, "Blues");
        return seeded;
    }

    /** {@code noteLiteral} is a GraphQL literal: a quoted string or {@code null}. */
    private GraphQlTester.Response dispute(
            HttpGraphQlTester tester, String forGameId, String noteLiteral, String selection) {
        return tester.document("""
                        mutation { disputeGameResult(input: { gameId: "%s", note: %s }) { __typename %s } }
                        """.formatted(forGameId, noteLiteral, selection)).execute();
    }

    private Long resultRows(String forGameId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game_result where id = ?", Long.class, Long.valueOf(forGameId));
    }

    private Long auditRows(String forGameId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game_result_audit where game_id = ?", Long.class, Long.valueOf(forGameId));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
