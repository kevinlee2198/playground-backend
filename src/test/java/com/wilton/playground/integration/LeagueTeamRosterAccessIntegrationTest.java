package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * {@code LeagueTeam.roster} returns active entries only, except to viewers allowed {@code list_departed}
 * (league admins and admins of the owning organization), who also see removed entries with {@code removedAt}.
 */
class LeagueTeamRosterAccessIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures fixtures;
    private String leagueId;
    private String seasonId;
    private String teamId;
    private String playerA;
    private String playerB;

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
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));

        playerA = fixtures.createPlaceholderPlayer(leagueId, "Alice");
        playerB = fixtures.createPlaceholderPlayer(leagueId, "Bob");
        fixtures.addPlayerToTeam(teamId, playerA);
        fixtures.addPlayerToTeam(teamId, playerB);
        fixtures.removePlayerFromTeam(teamId, playerB);
    }

    @Test
    void anonymous_seesOnlyActiveRosterEntries() {
        assertOnlyActivePlayerA(graphQlTester);
    }

    @Test
    void stranger_and_member_seeOnlyActiveRosterEntries() {
        assertOnlyActivePlayerA(stranger);
        assertOnlyActivePlayerA(member);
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
        // Team already has A (active) and B (removed). Interleave so removed rows sit between active rows.
        String playerC = fixtures.createPlaceholderPlayer(leagueId, "Cara");
        String playerD = fixtures.createPlaceholderPlayer(leagueId, "Dan");
        String playerE = fixtures.createPlaceholderPlayer(leagueId, "Eve");
        fixtures.addPlayerToTeam(teamId, playerC);
        fixtures.addPlayerToTeam(teamId, playerD);
        fixtures.removePlayerFromTeam(teamId, playerD);
        fixtures.addPlayerToTeam(teamId, playerE);

        GraphQlTester.Response first = roster(stranger, "first: 2");
        List<String> collected = new ArrayList<>(first.path("league.teams.edges[0].node.roster.edges[*].node.player.id")
                .entityList(String.class)
                .hasSize(2)
                .get());
        String endCursor = first.path("league.teams.edges[0].node.roster.pageInfo.endCursor")
                .entity(String.class)
                .get();

        GraphQlTester.Response second = roster(stranger, "first: 2, after: \"%s\"".formatted(endCursor));
        collected.addAll(second.path("league.teams.edges[0].node.roster.edges[*].node.player.id")
                .entityList(String.class)
                .hasSize(1)
                .get());
        second.path("league.teams.edges[0].node.roster.edges[*].node.removedAt")
                .entityList(Object.class)
                .satisfies(values -> assertThat(values).allMatch(value -> value == null));

        assertThat(collected).containsExactly(playerA, playerC, playerE);
    }

    private void assertOnlyActivePlayerA(GraphQlTester tester) {
        GraphQlTester.Response response = roster(tester, "first: 10");
        response.errors().verify();
        response.path("league.teams.edges[0].node.roster.edges[*].node.player.id")
                .entityList(String.class)
                .containsExactly(playerA);
        response.path("league.teams.edges[0].node.roster.edges[*].node.removedAt")
                .entityList(Object.class)
                .satisfies(values -> assertThat(values).allMatch(value -> value == null));
    }

    private void assertAdminSeesRemovedEntry(GraphQlTester tester) {
        GraphQlTester.Response response = roster(tester, "first: 10");
        response.path("league.teams.edges[0].node.roster.edges[*].node.player.id")
                .entityList(String.class)
                .containsExactly(playerA, playerB);
        response.path("league.teams.edges[0].node.roster.edges[0].node.removedAt")
                .valueIsNull()
                .path("league.teams.edges[0].node.roster.edges[1].node.removedAt")
                .hasValue();
    }

    private GraphQlTester.Response roster(GraphQlTester tester, String args) {
        return tester.document("""
                        query { league(idOrSlug: "%s") { teams(seasonId: "%s", first: 10) { edges { node {
                          roster(%s) {
                            edges { node { player { id } removedAt } }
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
