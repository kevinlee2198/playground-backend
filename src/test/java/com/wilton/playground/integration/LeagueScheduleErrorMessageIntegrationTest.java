package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class LeagueScheduleErrorMessageIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
                fixtures.createLeague(orgId, "Singles League", "PUBLIC", "tennis: { format: SINGLES, bestOf: 3 }"));
    }

    private static League withSeasonAndTeams(LeagueTestFixtures fixtures, String leagueId) {
        String seasonId = fixtures.createSeason(leagueId);
        return new League(
                leagueId, seasonId, fixtures.createTeam(seasonId, "Home"), fixtures.createTeam(seasonId, "Away"));
    }

    private static String row(League league, int daysAhead) {
        return """
                { seasonId: "%s", homeTeamId: "%s", awayTeamId: "%s", localStart: "%s" }""".formatted(
                        league.seasonId(),
                        league.homeTeamId(),
                        league.awayTeamId(),
                        LocalDateTime.now().plusDays(daysAhead));
    }

    private int gameRows(String leagueId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from game where season_id in (select id from season where league_id = ?)",
                Integer.class,
                Long.parseLong(leagueId));
    }

    private record League(String id, String seasonId, String homeTeamId, String awayTeamId) {}
}
