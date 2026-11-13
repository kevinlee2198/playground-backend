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
    void archivedOrganization_resolvesById_anonymous() {
        String orgId = archivedOrganizationId();

        assertResolves(graphQlTester, orgId, orgId);
    }

    @Test
    void archivedOrganization_resolvesById_signedInStranger() {
        String orgId = archivedOrganizationId();

        assertResolves(stranger, orgId, orgId);
    }

    @Test
    void archivedOrganization_resolvesBySlug_anonymous() {
        String orgId = leagues.createOrganization("Metro");
        String slug = slugOf(orgId);
        archiveOrganization(orgId);

        assertResolves(graphQlTester, slug, orgId);
    }

    @Test
    void archivedOrganization_resolvesBySlug_signedInStranger() {
        String orgId = leagues.createOrganization("Metro");
        String slug = slugOf(orgId);
        archiveOrganization(orgId);

        assertResolves(stranger, slug, orgId);
    }

    /** Archiving changes nothing about discovery: the archived organization stays out of both listings. */
    @Test
    void archivedOrganization_isNotListed_inSearchOrInMyOrganizations() {
        String orgId = leagues.createOrganization("Zephyr Hoops Club");
        archiveOrganization(orgId);

        stranger.document("""
                        query { organizations(first: 10, filter: { nameContains: "Zephyr" }) {
                          edges { node { id } }
                        } }
                        """)
                .execute()
                .errors()
                .verify()
                .path("organizations.edges[*].node.id")
                .entityList(String.class)
                .doesNotContain(orgId);
        admin.document("""
                        query { myOrganizations(first: 10) { edges { node { id } } } }
                        """)
                .execute()
                .errors()
                .verify()
                .path("myOrganizations.edges[*].node.id")
                .entityList(String.class)
                .doesNotContain(orgId);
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

    private String archivedOrganizationId() {
        String orgId = leagues.createOrganization("Metro");
        archiveOrganization(orgId);
        return orgId;
    }

    private void assertResolves(HttpGraphQlTester caller, String idOrSlug, String expectedOrgId) {
        caller.document("""
                        query { organization(idOrSlug: "%s") { id slug archivedAt } }
                        """.formatted(idOrSlug))
                .execute()
                .errors()
                .verify()
                .path("organization.id")
                .entity(String.class)
                .isEqualTo(expectedOrgId)
                .path("organization.archivedAt")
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
