package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The archived write-freeze on {@code updateLeague}, {@code updateGroup} and {@code updateOrganization}, through
 * the real controllers, services and Cerbos: a caller who may update an archived entity gets that aggregate's
 * archived error and nothing is written; everyone else gets the answer an active entity gives them.
 */
class ArchivedWriteFreezeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private Long memberId;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester("freeze-admin");
        member = provisionedTester("freeze-member");
        stranger = provisionedTester("freeze-stranger");
        memberId = getCurrentUserId(member);
        leagues = new LeagueTestFixtures(admin);
        groups = new GroupTestFixtures(admin);
    }

    // ============================================================================
    // League
    // ============================================================================

    @Test
    void archivedLeague_admin_update_returnsLeagueArchivedError_nameUnchanged() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        archiveLeague(leagueId);

        updateLeague(admin, "leagueId: \"%s\", name: \"Renamed\"".formatted(leagueId))
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("updateLeague.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("updateLeague.message")
                .entity(String.class)
                .isEqualTo("League " + leagueId + " is archived");
        assertThat(nameOf("league", leagueId)).isEqualTo("Hoops");
    }

    @Test
    void archivedLeague_emptyPatch_returnsLeagueArchivedError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        archiveLeague(leagueId);

        updateLeague(admin, "leagueId: \"%s\"".formatted(leagueId))
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("updateLeague.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
        assertThat(nameOf("league", leagueId)).isEqualTo("Hoops");
    }

    @Test
    void orgAdmin_archivedUnlistedLeague_returnsLeagueArchivedError() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "UNLISTED");
        HttpGraphQlTester orgAdmin = provisionedTester("freeze-org-admin");
        leagues.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        archiveLeague(leagueId);

        updateLeague(orgAdmin, "leagueId: \"%s\", name: \"Renamed\"".formatted(leagueId))
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("updateLeague.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
        assertThat(nameOf("league", leagueId)).isEqualTo("Hoops");
    }

    @Test
    void archivedUnlistedLeague_stranger_returnsLeagueNotFoundError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        archiveLeague(leagueId);

        updateLeague(stranger, "leagueId: \"%s\", name: \"Renamed\"".formatted(leagueId))
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeagueNotFoundError");
        assertThat(nameOf("league", leagueId)).isEqualTo("Hoops");
    }

    @Test
    void archivedLeague_member_returnsInsufficientLeagueRoleError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        leagues.addMember(leagueId, member, memberId);
        archiveLeague(leagueId);

        updateLeague(member, "leagueId: \"%s\", name: \"Renamed\"".formatted(leagueId))
                .path("updateLeague.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
        assertThat(nameOf("league", leagueId)).isEqualTo("Hoops");
    }

    // ============================================================================
    // Group
    // ============================================================================

    @Test
    void archivedGroup_admin_update_returnsGroupArchivedError_nameUnchanged() {
        String groupId = groups.createGroup("Pickup");
        archiveGroup(groupId);

        updateGroup(admin, groupId, "... on GroupArchivedError { groupId }")
                .path("updateGroup.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("updateGroup.groupId")
                .entity(String.class)
                .isEqualTo(groupId)
                .path("updateGroup.message")
                .entity(String.class)
                .isEqualTo("Group " + groupId + " is archived");
        assertThat(nameOf("casual_group", groupId)).isEqualTo("Pickup");
    }

    @Test
    void archivedGroup_member_returnsInsufficientGroupRoleError() {
        String groupId = groups.createGroup("Pickup");
        groups.addGroupMember(groupId, memberId);
        archiveGroup(groupId);

        updateGroup(member, groupId, "")
                .path("updateGroup.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError");
        assertThat(nameOf("casual_group", groupId)).isEqualTo("Pickup");
    }

    /** Groups have no read step (O-A1-2); this pins parity, not which error that is. */
    @Test
    void group_stranger_sameAnswerForArchivedAndActiveGroup() {
        String archivedGroupId = groups.createGroup("Pickup");
        String activeGroupId = groups.createGroup("Runs");
        archiveGroup(archivedGroupId);

        String archivedAnswer = updateGroup(stranger, archivedGroupId, "")
                .path("updateGroup.__typename")
                .entity(String.class)
                .get();
        String activeAnswer = updateGroup(stranger, activeGroupId, "")
                .path("updateGroup.__typename")
                .entity(String.class)
                .get();

        assertThat(archivedAnswer).isEqualTo(activeAnswer);
        assertThat(nameOf("casual_group", archivedGroupId)).isEqualTo("Pickup");
        assertThat(nameOf("casual_group", activeGroupId)).isEqualTo("Runs");
    }

    // ============================================================================
    // Organization
    // ============================================================================

    @Test
    void archivedOrganization_admin_update_returnsOrganizationArchivedError_nameUnchanged() {
        String orgId = leagues.createOrganization("Metro");
        archiveOrganization(orgId);

        updateOrganization(admin, orgId)
                .path("updateOrganization.__typename")
                .entity(String.class)
                .isEqualTo("OrganizationArchivedError")
                .path("updateOrganization.organizationId")
                .entity(String.class)
                .isEqualTo(orgId)
                .path("updateOrganization.message")
                .entity(String.class)
                .isEqualTo("Organization " + orgId + " is archived");
        assertThat(nameOf("organization", orgId)).isEqualTo("Metro");
    }

    @Test
    void archivedOrganization_nonAdmin_returnsInsufficientOrganizationRoleError() {
        String orgId = leagues.createOrganization("Metro");
        archiveOrganization(orgId);

        updateOrganization(stranger, orgId)
                .path("updateOrganization.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientOrganizationRoleError");
        assertThat(nameOf("organization", orgId)).isEqualTo("Metro");
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private GraphQlTester.Response updateLeague(HttpGraphQlTester caller, String input) {
        return caller.document("""
                        mutation { updateLeague(input: { %s }) {
                          __typename
                          ... on Error { message }
                          ... on LeagueArchivedError { leagueId }
                        } }
                        """.formatted(input)).execute();
    }

    /**
     * {@code extraSelection} is spread into the result union. The guards pass none, so they also run against a
     * schema whose {@code UpdateGroupResult} lacks {@code GroupArchivedError}.
     */
    private GraphQlTester.Response updateGroup(HttpGraphQlTester caller, String groupId, String extraSelection) {
        return caller.document("""
                        mutation { updateGroup(input: { groupId: "%s", name: "Renamed" }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(groupId, extraSelection)).execute();
    }

    private GraphQlTester.Response updateOrganization(HttpGraphQlTester caller, String orgId) {
        return caller.document("""
                        mutation { updateOrganization(input: { organizationId: "%s", name: "Renamed" }) {
                          __typename
                          ... on Error { message }
                          ... on OrganizationArchivedError { organizationId }
                        } }
                        """.formatted(orgId)).execute();
    }

    private void archiveLeague(String leagueId) {
        admin.document("""
                        mutation { archiveLeague(leagueId: "%s") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");
    }

    private void archiveGroup(String groupId) {
        admin.document("""
                        mutation { archiveGroup(groupId: "%s") { __typename } }
                        """.formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");
    }

    private void archiveOrganization(String orgId) {
        admin.document("""
                        mutation { archiveOrganization(organizationId: "%s") { __typename } }
                        """.formatted(orgId))
                .execute()
                .path("archiveOrganization.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveOrganizationResponse");
    }

    /** The persisted name, read past the GraphQL layer; {@code table} is always a literal in this class. */
    private String nameOf(String table, String id) {
        return jdbcTemplate.queryForObject(
                "select name from " + table + " where id = ?", String.class, Long.parseLong(id));
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
