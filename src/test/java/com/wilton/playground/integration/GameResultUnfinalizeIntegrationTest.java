package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class GameResultUnfinalizeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private HttpGraphQlTester awayCaptain;
    private LeagueTestFixtures fixtures;

    @BeforeEach
    void setUpUsers() {
        owner = provisionedTester("ru-owner");
        awayCaptain = provisionedTester("ru-away-captain");
        fixtures = new LeagueTestFixtures(owner);
    }

    @ParameterizedTest(name = "3-{0}")
    @ValueSource(ints = {1, 3})
    void unfinalize_confirmedLeagueGame_returnsResultToAwaitingConfirm_andWritesAudit(int awayPoints) {
        String orgId = fixtures.createOrganization("Unfinalize Org");
        String leagueId = fixtures.createLeague(orgId, "Unfinalize League", "PUBLIC");
        String seasonId = fixtures.createSeason(leagueId);
        String redsId = fixtures.createTeam(seasonId, "Reds");
        String bluesId = fixtures.createTeam(seasonId, "Blues");
        Long awayCaptainId = getCurrentUserId(awayCaptain);
        fixtures.addMember(leagueId, awayCaptain, awayCaptainId);
        fixtures.rosterAndCaptain(bluesId, fixtures.leaguePlayerId(leagueId, awayCaptainId), awayCaptainId);
        String gameId = fixtures.scheduleGame(leagueId, seasonId, redsId, bluesId, "PUBLIC");
        String homeTi = fixtures.teamInstanceId(gameId, "Reds");
        String awayTi = fixtures.teamInstanceId(gameId, "Blues");
        fixtures.reportWithScore(owner, gameId, homeTi, 3, awayTi, awayPoints);
        awayCaptain
                .document("""
                        mutation { confirmGameResult(input: { gameId: "%s" }) { __typename } }
                        """.formatted(gameId))
                .execute()
                .path("confirmGameResult.__typename")
                .entity(String.class)
                .isEqualTo("ConfirmGameResultResponse");
        assertThat(confirmedAt(gameId)).as("confirmed_at before unfinalize").isNotNull();

        owner.document("""
                        mutation {
                          unfinalizeGameResults(input: { id: %s }) {
                            ... on UnfinalizeGameResultsResponse { game { gameStatus outcome } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("unfinalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE")
                .path("unfinalizeGameResults.game.outcome")
                .entity(String.class)
                .isEqualTo("REPORTED_AWAITING_CONFIRM");

        assertThat(confirmedAt(gameId)).as("confirmed_at after unfinalize").isNull();
        assertThat(jdbcTemplate.queryForObject(
                        "select confirmed_by_id from game_result where id = ?", Long.class, Long.valueOf(gameId)))
                .isNull();
        assertThat(jdbcTemplate.queryForList(
                        "select action, actor_id from game_result_audit where game_id = ?", Long.valueOf(gameId)))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row).containsEntry("action", "UNFINALIZE");
                    assertThat(row.get("actor_id")).isEqualTo(getCurrentUserId(owner));
                });
    }

    @Test
    void unfinalize_casualGame_unchanged() {
        String gameId = owner.document("""
                        mutation {
                          createGame(input: { basketball: {
                            requestId: "%s",
                            localStart: "2026-04-01T18:00", timeZone: "UTC",
                            description: "Pickup game",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) { ... on CreateGameResponse { game { id } } }
                        }
                        """.formatted(UUID.randomUUID()))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
        lifecycle("startGame", gameId);
        lifecycle("endGame", gameId);
        lifecycle("finalizeGameResults", gameId);

        owner.document("""
                        mutation {
                          unfinalizeGameResults(input: { id: %s }) {
                            ... on UnfinalizeGameResultsResponse { game { gameStatus } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("unfinalizeGameResults.game.gameStatus")
                .entity(String.class)
                .isEqualTo("COMPLETE");

        assertThat(jdbcTemplate.queryForObject("select count(*) from game_result_audit", Long.class))
                .isZero();
    }

    private void lifecycle(String mutation, String gameId) {
        owner.document("""
                        mutation { %s(input: { id: %s }) { __typename } }
                        """.formatted(mutation, gameId))
                .execute()
                .path(mutation + ".__typename")
                .hasValue();
    }

    private Object confirmedAt(String gameId) {
        return jdbcTemplate.queryForObject(
                "select confirmed_at from game_result where id = ?", Object.class, Long.valueOf(gameId));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
