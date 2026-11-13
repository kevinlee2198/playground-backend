package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * An archived organization resolves by id and slug, through the real controllers, services and Cerbos, and the
 * leagues under it keep returning it from the non-null {@code League.organization}. Each league is created
 * before its organization is archived, because {@code createLeague} refuses an archived organization.
 */
class ArchivedOrganizationLookupIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester admin;
    private HttpGraphQlTester stranger;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester("lookup-admin");
        stranger = provisionedTester("lookup-stranger");
        leagues = new LeagueTestFixtures(admin);
    }

    @Test
    void archivedOrganization_resolvesByIdAndSlug_withArchivedAt() {
        String orgId = leagues.createOrganization("Metro");
        String slug = slugOf(orgId);
        archiveOrganization(orgId);

        for (HttpGraphQlTester caller : new HttpGraphQlTester[] {graphQlTester, stranger}) {
            for (String idOrSlug : new String[] {orgId, slug}) {
                caller.document("""
                                query { organization(idOrSlug: "%s") { id slug archivedAt } }
                                """.formatted(idOrSlug))
                        .execute()
                        .errors()
                        .verify()
                        .path("organization.id")
                        .entity(String.class)
                        .isEqualTo(orgId)
                        .path("organization.archivedAt")
                        .hasValue();
            }
        }
    }

    @Test
    void leagueUnderArchivedOrganization_resolvesItsOrganization() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "PUBLIC");
        archiveOrganization(orgId);

        stranger.document("""
                        query { league(idOrSlug: "%s") { id organization { id archivedAt } } }
                        """.formatted(leagueId))
                .execute()
                .errors()
                .verify()
                .path("league.organization.id")
                .entity(String.class)
                .isEqualTo(orgId)
                .path("league.organization.archivedAt")
                .hasValue();
    }

    @Test
    void myLeagues_withALeagueUnderAnArchivedOrganization_returnsTheConnection() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "PUBLIC");
        archiveOrganization(orgId);

        admin.document("""
                        query { myLeagues(first: 10) { edges { node { id organization { id archivedAt } } } } }
                        """)
                .execute()
                .errors()
                .verify()
                .path("myLeagues.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("myLeagues.edges[0].node.organization.id")
                .entity(String.class)
                .isEqualTo(orgId)
                .path("myLeagues.edges[0].node.organization.archivedAt")
                .hasValue();
    }

    /** A league of an archived organization stays ACTIVE (F8), so its own write path is unaffected. */
    @Test
    void leagueOfArchivedOrganization_staysUpdatable_andReturnsItsOrganization() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "PUBLIC");
        archiveOrganization(orgId);

        admin.document("""
                        mutation { updateLeague(input: { leagueId: "%s", name: "Renamed" }) {
                          __typename
                          ... on UpdateLeagueResponse { league { name organization { id archivedAt } } }
                        } }
                        """.formatted(leagueId))
                .execute()
                .errors()
                .verify()
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("UpdateLeagueResponse")
                .path("updateLeague.league.name")
                .entity(String.class)
                .isEqualTo("Renamed")
                .path("updateLeague.league.organization.id")
                .entity(String.class)
                .isEqualTo(orgId)
                .path("updateLeague.league.organization.archivedAt")
                .hasValue();
    }

    private String slugOf(String orgId) {
        String slug = admin.document("""
                        query { organization(idOrSlug: "%s") { slug } }
                        """.formatted(orgId))
                .execute()
                .errors()
                .verify()
                .path("organization.slug")
                .entity(String.class)
                .get();
        assertThat(slug).isNotBlank();
        return slug;
    }

    private void archiveOrganization(String orgId) {
        admin.document("""
                        mutation { archiveOrganization(organizationId: "%s") { __typename } }
                        """.formatted(orgId))
                .execute()
                .errors()
                .verify()
                .path("archiveOrganization.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveOrganizationResponse");
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
