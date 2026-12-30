package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class LeagueTeamRosterAccessIntegrationTest extends AbstractIntegrationTest {

    private static final String NAMES = "league.teams.edges[0].node.roster.edges[*].node.person.name";

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String seasonId;
    private String teamId;

    @BeforeEach
    void seedLeague() {
        admin = provisionedTester("roster-admin");
        member = provisionedTester("roster-member");
        orgAdmin = provisionedTester("roster-org-admin");
        stranger = provisionedTester("roster-stranger");

        fixtures = new LeagueTestFixtures(admin);
        String orgId = fixtures.createOrganization("Roster Org");
        leagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        seasonId = fixtures.createSeason(leagueId);
        teamId = fixtures.createTeam(seasonId, "Reds");
        fixtures.addMember(leagueId, member, getCurrentUserId(member));
        fixtures.addOrgAdmin(orgId, orgAdmin, getCurrentUserId(orgAdmin));

        putOnTeam("Alice");
        fixtures.removePlayerFromTeam(teamId, putOnTeam("Bob"));
    }

    @Test
    void anonymous_seesOnlyActiveRosterEntries() {
        assertOnlyAlice(graphQlTester);
    }

    @Test
    void stranger_and_member_seeOnlyActiveRosterEntries() {
        assertOnlyAlice(stranger);
        assertOnlyAlice(member);
    }

    @Test
    void leagueAdmin_seesRemovedEntryWithRemovedAt() {
        assertAdminSeesRemovedEntry(admin);
    }

    @Test
    void orgAdminWithoutMembership_seesRemovedEntry() {
        assertAdminSeesRemovedEntry(orgAdmin);
    }

    @Test
    void rosterPaging_activeOnly_keysetIsContiguous() {
        putOnTeam("Cara");
        fixtures.removePlayerFromTeam(teamId, putOnTeam("Dan"));
        putOnTeam("Eve");

        GraphQlTester.Response first = roster(stranger, "first: 2");
        List<String> collected = new ArrayList<>(
                first.path(NAMES).entityList(String.class).hasSize(2).get());
        String endCursor = first.path("league.teams.edges[0].node.roster.pageInfo.endCursor")
                .entity(String.class)
                .get();

        GraphQlTester.Response second = roster(stranger, "first: 2, after: \"%s\"".formatted(endCursor));
        collected.addAll(second.path(NAMES).entityList(String.class).hasSize(1).get());
        second.path("league.teams.edges[0].node.roster.edges[*].node.removedAt")
                .entityList(Object.class)
                .satisfies(values -> assertThat(values).allMatch(value -> value == null));

        assertThat(collected).containsExactly("Alice", "Cara", "Eve");
    }

    private String putOnTeam(String name) {
        String memberId = fixtures.addTypedName(leagueId, name);
        fixtures.addPlayerToTeam(teamId, memberId);
        return memberId;
    }

    private void assertOnlyAlice(GraphQlTester tester) {
        GraphQlTester.Response response = roster(tester, "first: 10");
        response.errors().verify();
        response.path(NAMES).entityList(String.class).containsExactly("Alice");
        response.path("league.teams.edges[0].node.roster.edges[*].node.removedAt")
                .entityList(Object.class)
                .satisfies(values -> assertThat(values).allMatch(value -> value == null));
    }

    private void assertAdminSeesRemovedEntry(GraphQlTester tester) {
        GraphQlTester.Response response = roster(tester, "first: 10");
        response.path(NAMES).entityList(String.class).containsExactly("Alice", "Bob");
        response.path("league.teams.edges[0].node.roster.edges[0].node.removedAt")
                .valueIsNull()
                .path("league.teams.edges[0].node.roster.edges[1].node.removedAt")
                .hasValue();
    }

    private GraphQlTester.Response roster(GraphQlTester tester, String args) {
        return tester.document("""
                        query { league(idOrSlug: "%s") { teams(seasonId: "%s", first: 10) { edges { node {
                          roster(%s) {
                            edges { node { person { name } removedAt } }
                            pageInfo { endCursor }
                          }
                        } } } } }
                        """.formatted(leagueId, seasonId, args)).execute();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
