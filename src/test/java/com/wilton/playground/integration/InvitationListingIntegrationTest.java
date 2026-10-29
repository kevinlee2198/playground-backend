package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * I5: {@code League/Group.invitations} and {@code inviteLinks} are owner-admin listings gated by one {@code list}
 * check through the real batched Cerbos path (no mocks). Everyone else gets an empty connection, never an error.
 */
class InvitationListingIntegrationTest extends AbstractIntegrationTest {

    private static final String NODE_FIELDS = """
            invitations%s { edges { cursor node {
              id status owner { __typename id } invitedBy { id } invitee { id }
            } } pageInfo { hasNextPage } }
            inviteLinks%s { edges { node { id owner { __typename id } createdBy { id } } } pageInfo { hasNextPage } }
            """;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester provisioned(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    // ---------------- list allow ----------------

    @Test
    void leagueAdmin_seesInvitationsAndLinks() {
        HttpGraphQlTester creator = provisioned("listing-promote-creator");
        Long creatorId = getCurrentUserId(creator);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(creator);
        String leagueId =
                fixtures.createLeague(fixtures.createOrganization("Promote Org"), "Promote League", "UNLISTED");
        HttpGraphQlTester promoted = provisioned("listing-promote-member");
        Long promotedId = getCurrentUserId(promoted);
        fixtures.addMember(leagueId, promoted, promotedId);
        fixtures.promoteToAdmin(leagueId, promotedId);
        Long inviteeId = getCurrentUserId(provisioned("listing-promote-invitee"));
        String invitationId =
                sendInvitations(creator, "leagueId", leagueId, inviteeId).getFirst();
        String linkId = createInviteLink(creator, "leagueId", leagueId);

        listings(promoted, "league", leagueId, "", "")
                .path("league.invitations.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(invitationId)
                .path("league.invitations.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("SENT")
                .path("league.invitations.edges[0].node.owner.__typename")
                .entity(String.class)
                .isEqualTo("League")
                .path("league.invitations.edges[0].node.owner.id")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("league.invitations.edges[0].node.invitedBy.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(creatorId))
                .path("league.invitations.edges[0].node.invitee.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(inviteeId))
                .path("league.inviteLinks.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(linkId)
                .path("league.inviteLinks.edges[0].node.owner.id")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("league.inviteLinks.edges[0].node.createdBy.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(creatorId));
    }

    @Test
    void orgAdmin_seesLeagueListings() {
        HttpGraphQlTester creator = provisioned("listing-org-creator");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(creator);
        String orgId = fixtures.createOrganization("Org Admin Org");
        String leagueId = fixtures.createLeague(orgId, "Org Admin League", "UNLISTED");
        HttpGraphQlTester orgAdmin = provisioned("listing-org-admin");
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        Long inviteeId = getCurrentUserId(provisioned("listing-org-invitee"));
        String invitationId =
                sendInvitations(creator, "leagueId", leagueId, inviteeId).getFirst();
        String linkId = createInviteLink(creator, "leagueId", leagueId);

        listings(orgAdmin, "league", leagueId, "", "")
                .path("league.invitations.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(invitationId)
                .path("league.inviteLinks.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(linkId);
    }

    @Test
    void groupAdmin_seesGroupListings() {
        HttpGraphQlTester creator = provisioned("listing-group-creator");
        String groupId = createGroup(creator, "Listing Group");
        HttpGraphQlTester promoted = provisioned("listing-group-member");
        Long promotedId = getCurrentUserId(promoted);
        addGroupMember(creator, groupId, promotedId);
        promoteToGroupAdmin(creator, groupId, promotedId);
        Long inviteeId = getCurrentUserId(provisioned("listing-group-invitee"));
        String invitationId =
                sendInvitations(creator, "groupId", groupId, inviteeId).getFirst();
        String linkId = createInviteLink(creator, "groupId", groupId);

        listings(promoted, "group", groupId, "", "")
                .path("group.invitations.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(invitationId)
                .path("group.invitations.edges[0].node.owner.__typename")
                .entity(String.class)
                .isEqualTo("Group")
                .path("group.inviteLinks.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(linkId)
                .path("group.inviteLinks.edges[0].node.owner.id")
                .entity(String.class)
                .isEqualTo(groupId);
    }

    // ---------------- list deny: empty connections ----------------

    @Test
    void member_getsEmptyConnections() {
        HttpGraphQlTester creator = provisioned("listing-member-creator");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(creator);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Member Org"), "Member League", "UNLISTED");
        String groupId = createGroup(creator, "Member Group");
        HttpGraphQlTester member = provisioned("listing-member");
        Long memberId = getCurrentUserId(member);
        fixtures.addMember(leagueId, member, memberId);
        addGroupMember(creator, groupId, memberId);
        Long inviteeId = getCurrentUserId(provisioned("listing-member-invitee"));
        sendInvitations(creator, "leagueId", leagueId, inviteeId);
        createInviteLink(creator, "leagueId", leagueId);
        sendInvitations(creator, "groupId", groupId, inviteeId);
        createInviteLink(creator, "groupId", groupId);

        assertEmpty(listings(member, "league", leagueId, "", ""), "league");
        assertEmpty(listings(member, "group", groupId, "", ""), "group");
    }

    @Test
    void stranger_getsEmptyConnections() {
        String leagueId = publicLeagueWithListings("listing-stranger-creator", "listing-stranger-invitee");

        assertEmpty(listings(provisioned("listing-stranger"), "league", leagueId, "", ""), "league");
    }

    @Test
    void anonymous_getsEmptyConnections() {
        String leagueId = publicLeagueWithListings("listing-anon-creator", "listing-anon-invitee");

        assertEmpty(listings(graphQlTester, "league", leagueId, "", ""), "league");
    }

    // ---------------- filters and paging ----------------

    @Test
    void statusFilter_defaultsToSent_andExplicitNullListsAll() {
        HttpGraphQlTester admin = provisioned("listing-status-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Status Org"), "Status League", "PUBLIC");
        List<String> ids = sendInvitations(
                admin,
                "leagueId",
                leagueId,
                getCurrentUserId(provisioned("listing-status-a")),
                getCurrentUserId(provisioned("listing-status-b")));
        revokeInvitation(admin, ids.getFirst());

        invitationIds(admin, leagueId, "").containsExactly(ids.get(1));
        invitationIds(admin, leagueId, "(status: REVOKED)").containsExactly(ids.getFirst());
        assertThat(invitationIds(admin, leagueId, "(status: null)").get()).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void sentListing_excludesOverdueRows_untilSwept() {
        HttpGraphQlTester admin = provisioned("listing-overdue-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Overdue Org"), "Overdue League", "PUBLIC");
        List<String> ids = sendInvitations(
                admin,
                "leagueId",
                leagueId,
                getCurrentUserId(provisioned("listing-overdue-a")),
                getCurrentUserId(provisioned("listing-overdue-b")));
        String overdue = ids.getFirst();
        jdbcTemplate.update(
                "UPDATE invitation SET expires_at = NOW() - INTERVAL '1 hour' WHERE id = ?", Long.valueOf(overdue));

        invitationIds(admin, leagueId, "").containsExactly(ids.get(1));
        listings(admin, "league", leagueId, "(status: null)", "")
                .path("league.invitations.edges[?(@.node.id == '%s')].node.status".formatted(overdue))
                .entityList(String.class)
                .containsExactly("EXPIRED");
        assertThat(invitationIds(admin, leagueId, "(status: null)").get()).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void inviteLinks_excludeInactiveByDefault() {
        HttpGraphQlTester admin = provisioned("listing-links-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Links Org"), "Links League", "PUBLIC");
        String revoked = createInviteLink(admin, "leagueId", leagueId);
        String active = createInviteLink(admin, "leagueId", leagueId);
        revokeInviteLink(admin, revoked);

        inviteLinkIds(admin, leagueId, "").containsExactly(active);
    }

    @Test
    void includeInactive_true_listsRevoked() {
        HttpGraphQlTester admin = provisioned("listing-inactive-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId =
                fixtures.createLeague(fixtures.createOrganization("Inactive Org"), "Inactive League", "PUBLIC");
        String revoked = createInviteLink(admin, "leagueId", leagueId);
        String active = createInviteLink(admin, "leagueId", leagueId);
        revokeInviteLink(admin, revoked);

        inviteLinkIds(admin, leagueId, "(includeInactive: true)").containsExactly(active, revoked);
    }

    @Test
    void firstAfter_pagesNewestFirst() {
        HttpGraphQlTester admin = provisioned("listing-paging-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Paging Org"), "Paging League", "PUBLIC");
        List<String> ids = sendInvitations(
                admin,
                "leagueId",
                leagueId,
                getCurrentUserId(provisioned("listing-paging-a")),
                getCurrentUserId(provisioned("listing-paging-b")),
                getCurrentUserId(provisioned("listing-paging-c")));
        List<String> newestFirst = ids.stream()
                .sorted(Comparator.comparingLong((String id) -> Long.parseLong(id))
                        .reversed())
                .toList();

        GraphQlTester.Response first = listings(admin, "league", leagueId, "(first: 2)", "");
        first.path("league.invitations.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(newestFirst.get(0), newestFirst.get(1))
                .path("league.invitations.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(true);
        String cursor = first.path("league.invitations.edges[1].cursor")
                .entity(String.class)
                .get();

        listings(admin, "league", leagueId, "(first: 2, after: \"%s\")".formatted(cursor), "")
                .path("league.invitations.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(newestFirst.get(2))
                .path("league.invitations.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    // ---------------- helpers ----------------

    private GraphQlTester.Response listings(
            GraphQlTester viewer, String ownerField, String ownerId, String invitationArgs, String linkArgs) {
        return viewer.document("query { %s(idOrSlug: \"%s\") { %s } }"
                        .formatted(ownerField, ownerId, NODE_FIELDS.formatted(invitationArgs, linkArgs)))
                .execute();
    }

    private GraphQlTester.EntityList<String> invitationIds(HttpGraphQlTester viewer, String leagueId, String args) {
        return listings(viewer, "league", leagueId, args, "")
                .path("league.invitations.edges[*].node.id")
                .entityList(String.class);
    }

    private GraphQlTester.EntityList<String> inviteLinkIds(HttpGraphQlTester viewer, String leagueId, String args) {
        return listings(viewer, "league", leagueId, "", args)
                .path("league.inviteLinks.edges[*].node.id")
                .entityList(String.class);
    }

    private static void assertEmpty(GraphQlTester.Response response, String ownerField) {
        for (String connection : List.of("invitations", "inviteLinks")) {
            String base = ownerField + "." + connection;
            assertThat(response.path(base + ".edges").entityList(Object.class).get())
                    .as(base + " edges")
                    .isEmpty();
            response.path(base + ".pageInfo.hasNextPage").entity(Boolean.class).isEqualTo(false);
        }
    }

    /** A PUBLIC league (readable by anyone) with one pending invitation and one active link. */
    private String publicLeagueWithListings(String creatorSub, String inviteeSub) {
        HttpGraphQlTester creator = provisioned(creatorSub);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(creator);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Public Org"), "Public League", "PUBLIC");
        sendInvitations(creator, "leagueId", leagueId, getCurrentUserId(provisioned(inviteeSub)));
        createInviteLink(creator, "leagueId", leagueId);
        return leagueId;
    }

    private List<String> sendInvitations(
            HttpGraphQlTester admin, String ownerField, String ownerId, Long... inviteeIds) {
        StringBuilder recipients = new StringBuilder();
        for (Long inviteeId : inviteeIds) {
            recipients.append("{ userId: %d } ".formatted(inviteeId));
        }
        return admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: %s }, recipients: [%s]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(ownerField, ownerId, recipients))
                .execute()
                .path("sendInvitations.invitations[*].id")
                .entityList(String.class)
                .hasSize(inviteeIds.length)
                .get();
    }

    private void revokeInvitation(HttpGraphQlTester admin, String invitationId) {
        admin.document("mutation { revokeInvitation(invitationId: %s) { __typename } }".formatted(invitationId))
                .execute()
                .path("revokeInvitation.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInvitationResponse");
    }

    private String createInviteLink(HttpGraphQlTester admin, String ownerField, String ownerId) {
        return admin.document("""
                        mutation { createInviteLink(input: { owner: { %s: %s } }) {
                          ... on CreateInviteLinkResponse { inviteLink { id } }
                        } }
                        """.formatted(ownerField, ownerId))
                .execute()
                .path("createInviteLink.inviteLink.id")
                .entity(String.class)
                .get();
    }

    private void revokeInviteLink(HttpGraphQlTester admin, String linkId) {
        admin.document("mutation { revokeInviteLink(linkId: %s) { __typename } }".formatted(linkId))
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInviteLinkResponse");
    }

    private String createGroup(HttpGraphQlTester admin, String name) {
        return admin.document("""
                        mutation { createGroup(input: { name: "%s", timezone: "America/New_York" }) {
                          ... on CreateGroupResponse { group { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    private void addGroupMember(HttpGraphQlTester admin, String groupId, Long userId) {
        admin.document("""
                        mutation { addGroupMember(input: { groupId: %s, recipient: { userId: %d } }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
    }

    private void promoteToGroupAdmin(HttpGraphQlTester admin, String groupId, Long userId) {
        admin.document("""
                        mutation { promoteToGroupAdmin(input: { groupId: %s, userId: %d }) { __typename } }
                        """.formatted(groupId, userId))
                .execute()
                .path("promoteToGroupAdmin.__typename")
                .entity(String.class)
                .isEqualTo("PromoteToGroupAdminResponse");
    }
}
