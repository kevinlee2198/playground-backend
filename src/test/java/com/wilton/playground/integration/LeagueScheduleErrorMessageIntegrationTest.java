package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class LeagueScheduleErrorMessageIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createScheduledGames_rowFailsUnexpectedly_returnsFixedMessage_siblingRowsStillScheduled() {
        HttpGraphQlTester admin = provisionedTester("lsbu-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String orgId = fixtures.createOrganization("Batch Error Org");
        League healthy = league(fixtures, orgId, "Healthy League");
        League broken = league(fixtures, orgId, "Broken League");
        jdbcTemplate.update("update league set game_defaults = null where id = ?", Long.parseLong(broken.id()));

        GraphQlTester.Response response = admin.document(
                        """
                        mutation { createScheduledGames(input: { games: [%s, %s, %s] }) {
                          ... on CreateScheduledGamesBatchResponse {
                            results { rowIndex result { __typename ... on Error { message } } }
                          }
                        } }""".formatted(row(healthy, 3), row(broken, 4), row(healthy, 5)))
                .execute();

        response.path("createScheduledGames.results[0].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse");
        response.path("createScheduledGames.results[1].result.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError");
        response.path("createScheduledGames.results[1].result.message")
                .entity(String.class)
                .isEqualTo("This game could not be scheduled. Try again.");
        response.path("createScheduledGames.results[2].result.__typename")
                .entity(String.class)
                .isEqualTo("CreateScheduledGameResponse");
        assertThat(gameRows(healthy.id())).isEqualTo(2);
        assertThat(gameRows(broken.id())).isZero();
    }

    @Test
    void createScheduledGames_singlesLeague_rowReturnsInvalidScheduleInputError_noGameRow() {
        HttpGraphQlTester admin = provisionedTester("lsbu-singles-batch-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        League singles = singlesLeague(fixtures, fixtures.createOrganization("Singles Batch Org"));

        GraphQlTester.Response response =
                admin.document("""
                        mutation { createScheduledGames(input: { games: [%s] }) {
                          ... on CreateScheduledGamesBatchResponse {
                            results { rowIndex result { __typename ... on Error { message } } }
                          }
                        } }""".formatted(row(singles, 3))).execute();

        response.path("createScheduledGames.results[0].result.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError");
        response.path("createScheduledGames.results[0].result.message")
                .entity(String.class)
                .isEqualTo("Scheduled league games need a team format");
        assertThat(gameRows(singles.id())).isZero();
    }

    @Test
    void createScheduledGame_singlesLeague_returnsInvalidScheduleInputError_noGameRow() {
        HttpGraphQlTester admin = provisionedTester("lsbu-singles-single-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        League singles = singlesLeague(fixtures, fixtures.createOrganization("Singles Single Org"));

        admin.document("""
                        mutation { createScheduledGame(input: %s) {
                          __typename ... on Error { message }
                        } }""".formatted(row(singles, 3)))
                .execute()
                .path("createScheduledGame.__typename")
                .entity(String.class)
                .isEqualTo("InvalidScheduleInputError")
                .path("createScheduledGame.message")
                .entity(String.class)
                .isEqualTo("Scheduled league games need a team format");
        assertThat(gameRows(singles.id())).isZero();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private static League singlesLeague(LeagueTestFixtures fixtures, String orgId) {
        return withSeasonAndTeams(
                fixtures,
                fixtures.createLeague(
                        orgId, "Singles League", "PUBLIC", "TENNIS", "tennis: { format: SINGLES, bestOf: 3 }"));
    }

    private static League league(LeagueTestFixtures fixtures, String orgId, String name) {
        return withSeasonAndTeams(fixtures, fixtures.createLeague(orgId, name, "PUBLIC"));
    }

    private static League withSeasonAndTeams(LeagueTestFixtures fixtures, String leagueId) {
        String seasonId = fixtures.createSeason(leagueId);
        return new League(
                leagueId, seasonId, fixtures.createTeam(seasonId, "Home"), fixtures.createTeam(seasonId, "Away"));
    }

    private static String row(League league, int daysAhead) {
        return """
                { leagueId: "%s", seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", startDate: "%s" }""".formatted(
                        league.id(),
                        league.seasonId(),
                        league.homeTeamId(),
                        league.awayTeamId(),
                        Instant.now().plus(daysAhead, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS));
    }

    private int gameRows(String leagueId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game where league_id = ?", Integer.class, Long.parseLong(leagueId));
    }

    private record League(String id, String seasonId, String homeTeamId, String awayTeamId) {}
}
