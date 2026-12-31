package com.wilton.playground.integration;

import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueCompetitionIntegrationTest extends AbstractIntegrationTest {

    @Test
    void leagueTeamsFieldResolver_crossLeagueSeasonIdReturnsEmpty() {
        HttpGraphQlTester admin = authenticatedTester("cross-league-admin");
        provisionUser(admin);
        Long orgId = Long.parseLong(createOrganization(admin, "Cross Org"));

        Long leagueA = Long.parseLong(createLeague(admin, orgId, "League A"));
        Long leagueB = Long.parseLong(createLeague(admin, orgId, "League B"));

        Long seasonInB = Long.parseLong(createSeason(admin, leagueB, "2026"));
        createLeagueTeam(admin, seasonInB, "B-Team");

        admin.document("""
                        query { league(idOrSlug: "%d") {
                          teams(seasonId: "%d") { edges { node { id } } }
                        } }
                        """.formatted(leagueA, seasonInB))
                .execute()
                .path("league.teams.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    private String createOrganization(HttpGraphQlTester tester, String name) {
        return new LeagueTestFixtures(tester).createOrganization(name);
    }

    private String createLeague(HttpGraphQlTester tester, Long organizationId, String name) {
        return new LeagueTestFixtures(tester).createLeague(organizationId.toString(), name, "PUBLIC");
    }

    private String createSeason(HttpGraphQlTester tester, Long leagueId, String name) {
        return new LeagueTestFixtures(tester).createSeason(leagueId.toString(), name);
    }

    private String createLeagueTeam(HttpGraphQlTester tester, Long seasonId, String name) {
        return new LeagueTestFixtures(tester).createTeam(seasonId.toString(), name);
    }
}
