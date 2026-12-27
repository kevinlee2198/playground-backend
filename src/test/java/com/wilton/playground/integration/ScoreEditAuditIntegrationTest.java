package com.wilton.playground.integration;

import static com.wilton.playground.integration.ScoreFixtures.savePoints;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class ScoreEditAuditIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester homeCaptain;
    private HttpGraphQlTester awayCaptain;
    private Long homeId;
    private Long awayId;
    private LeagueTestFixtures fixtures;

    private String leagueId;
    private String gameId;
    private String homeTi;
    private String awayTi;

    @BeforeEach
    void setUp() {
        owner = provisionedTester("se-owner");
        homeCaptain = provisionedTester("se-home-captain");
        awayCaptain = provisionedTester("se-away-captain");
        homeId = getCurrentUserId(homeCaptain);
        awayId = getCurrentUserId(awayCaptain);
        fixtures = new LeagueTestFixtures(owner);

        String orgId = fixtures.createOrganization("Score Edit Org");
        leagueId = fixtures.createLeague(orgId, "Score Edit League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        fixtures.addMember(leagueId, homeCaptain, homeId);
        fixtures.addMember(leagueId, awayCaptain, awayId);
        fixtures.rosterAndCaptain(redsId, fixtures.leaguePlayerId(leagueId, homeId), homeId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayId), awayId);
        gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        homeTi = fixtures.teamInstanceId(gameId, "Reds");
        awayTi = fixtures.teamInstanceId(gameId, "Blues");
    }

    @Test
    void ownerEditsConfirmedGame_writesScoreEditAudit_withBeforeAfterScores() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        confirm(awayCaptain);
        assertThat(gameStatus()).isEqualTo("FINALIZED");
        sleepForFanOut();
        int homeBaseline = notificationCount(homeCaptain);
        int awayBaseline = notificationCount(awayCaptain);

        saveScore(owner, 0, 1);

        Map<String, Object> audit = jdbcTemplate.queryForMap("""
                select action, actor_id, winner_team_instance_id,
                       snapshot->'scoresBefore'->>? as home_before, snapshot->'scoresAfter'->>? as home_after,
                       snapshot->'scoresBefore'->>? as away_before, snapshot->'scoresAfter'->>? as away_after,
                       snapshot->>'winnerBefore' as winner_before, snapshot->>'winnerAfter' as winner_after
                from game_result_audit where game_id = ? and action = 'SCORE_EDIT'
                """, homeTi, homeTi, awayTi, awayTi, Long.valueOf(gameId));
        assertThat(audit.get("actor_id")).isEqualTo(getCurrentUserId(owner));
        assertThat(audit.get("home_before")).isEqualTo("3");
        assertThat(audit.get("home_after")).isEqualTo("0");
        assertThat(audit.get("away_before")).isEqualTo("1");
        assertThat(audit.get("away_after")).isEqualTo("1");
        assertThat(audit.get("winner_team_instance_id")).isEqualTo(Long.valueOf(awayTi));
        assertThat(audit.get("winner_before")).isEqualTo(homeTi);
        assertThat(audit.get("winner_after")).isEqualTo(awayTi);

        Awaitility.await()
                .pollDelay(Duration.ofSeconds(1))
                .atMost(Duration.ofSeconds(4))
                .untilAsserted(() -> {
                    assertThat(notificationCount(homeCaptain)).isEqualTo(homeBaseline);
                    assertThat(notificationCount(awayCaptain)).isEqualTo(awayBaseline);
                });
    }

    @Test
    void leagueAdminEditsConfirmedGame_writesScoreEditAudit() {
        HttpGraphQlTester coAdmin = provisionedTester("se-co-admin");
        Long coAdminId = getCurrentUserId(coAdmin);
        fixtures.addMember(leagueId, coAdmin, coAdminId);
        fixtures.promoteToAdmin(leagueId, coAdminId);
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        confirm(awayCaptain);

        saveScore(coAdmin, 0, 1);

        assertThat(jdbcTemplate.queryForList(
                        "select actor_id from game_result_audit where game_id = ? and action = 'SCORE_EDIT'",
                        Long.valueOf(gameId)))
                .singleElement()
                .satisfies(row -> assertThat(row.get("actor_id")).isEqualTo(coAdminId));
    }

    @Test
    void savingBothSidesOfAConfirmedGame_isAuditedOnlyWhenATotalChanges() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        confirm(awayCaptain);

        saveScore(owner, 3, 1);
        saveScore(owner, 0, 1);

        assertThat(jdbcTemplate.queryForList("""
                        select actor_id, winner_team_instance_id, snapshot->>'winnerBefore' as winner_before,
                               snapshot->'scoresBefore'->>? as home_before, snapshot->'scoresAfter'->>? as home_after
                        from game_result_audit where game_id = ? and action = 'SCORE_EDIT'
                        """, homeTi, homeTi, Long.valueOf(gameId)))
                .containsExactly(Map.of(
                        "actor_id",
                        getCurrentUserId(owner),
                        "winner_team_instance_id",
                        Long.valueOf(awayTi),
                        "winner_before",
                        homeTi,
                        "home_before",
                        "3",
                        "home_after",
                        "0"));
    }

    @Test
    void editBeforeConfirm_noAudit() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);

        saveScore(owner, 0, 1);

        assertThat(auditRows(gameId)).isZero();
    }

    @Test
    void editAfterVoid_noAudit() {
        fixtures.reportWithScore(homeCaptain, gameId, homeTi, 3, awayTi, 1);
        confirm(awayCaptain);
        owner.document("""
                        mutation { voidGameResult(input: { gameId: "%s", reason: "scorer mistake" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("voidGameResult.__typename")
                .entity(String.class)
                .isEqualTo("VoidGameResultResponse");
        assertThat(gameStatus()).isEqualTo("COMPLETE");
        long auditRowsAfterVoid = auditRows(gameId);

        saveScore(owner, 0, 1);

        assertThat(auditRows(gameId)).as("no SCORE_EDIT row after void").isEqualTo(auditRowsAfterVoid);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from game_result_audit where action = 'SCORE_EDIT'", Long.class))
                .isZero();
    }

    @Test
    void casualFinalizedGame_edit_noAudit() {
        String casualGameId = owner.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
        String teamA = addTeam(casualGameId, "Team A");
        String teamB = addTeam(casualGameId, "Team B");
        for (String mutation : List.of("startGame", "endGame", "finalizeGameResults")) {
            owner.document("""
                            mutation { %s(input: { id: %s }) { __typename } }
                            """.formatted(mutation, casualGameId))
                    .execute()
                    .path(mutation + ".__typename")
                    .hasValue();
        }

        assertThat(savePoints(owner, casualGameId, teamA, 7, teamB, 7)).isEqualTo("SaveGameScoreResponse");

        assertThat(jdbcTemplate.queryForObject("select count(*) from game_result_audit", Long.class))
                .isZero();
    }

    private String addTeam(String forGameId, String name) {
        return owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "%s" }}) {
                            ... on AddGameParticipantResponse { participant { ... on TeamInstance { id } } }
                          }
                        }
                        """.formatted(UUID.randomUUID(), forGameId, name))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private void saveScore(HttpGraphQlTester editor, int home, int away) {
        assertThat(savePoints(editor, gameId, homeTi, home, awayTi, away)).isEqualTo("SaveGameScoreResponse");
    }

    private void confirm(HttpGraphQlTester captain) {
        captain.document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
    }

    private String gameStatus() {
        return jdbcTemplate.queryForObject(
                "select game_status from game where id = ?", String.class, Long.valueOf(gameId));
    }

    private long auditRows(String forGameId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game_result_audit where game_id = ?", Long.class, Long.valueOf(forGameId));
    }

    private int notificationCount(HttpGraphQlTester tester) {
        return tester.document("""
                        query { notifications(first: 50) { edges { node { id } } } }
                        """)
                .execute()
                .path("notifications.edges")
                .entityList(Object.class)
                .get()
                .size();
    }

    private void sleepForFanOut() {
        Awaitility.await()
                .pollDelay(Duration.ofSeconds(1))
                .atMost(Duration.ofSeconds(3))
                .until(() -> true);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
