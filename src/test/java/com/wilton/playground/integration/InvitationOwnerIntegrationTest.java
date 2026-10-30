package com.wilton.playground.integration;

import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * I5: {@code Invitation.owner} / {@code InviteLink.owner} resolve to the League or Group only when the viewer may
 * read it, through the real batched Cerbos path (no mocks), and the invitation user fields resolve.
 */
class InvitationOwnerIntegrationTest extends AbstractIntegrationTest {

    private HttpGraphQlTester provisioned(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    @Test
    void adminSeesLeagueOwner() {
        HttpGraphQlTester admin = provisioned("owner-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Owner Org"), "Owner League", "PUBLIC");
        Long inviteeId = getCurrentUserId(provisioned("owner-invitee"));
        String leagueSlug = admin.document("query { league(idOrSlug: \"%s\") { slug } }".formatted(leagueId))
                .execute()
                .path("league.slug")
                .entity(String.class)
                .get();
        String orgSlug = admin.document(
                        "query { league(idOrSlug: \"%s\") { organization { slug } } }".formatted(leagueId))
                .execute()
                .path("league.organization.slug")
                .entity(String.class)
                .get();

        admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations {
                          owner { __typename id name slug ... on League { organization { slug } } }
                        } } } }
                        """.formatted(leagueId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].owner.__typename")
                .entity(String.class)
                .isEqualTo("League")
                .path("sendInvitations.invitations[0].owner.id")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("sendInvitations.invitations[0].owner.name")
                .entity(String.class)
                .isEqualTo("Owner League")
                .path("sendInvitations.invitations[0].owner.slug")
                .entity(String.class)
                .isEqualTo(leagueSlug)
                .path("sendInvitations.invitations[0].owner.organization.slug")
                .entity(String.class)
                .isEqualTo(orgSlug);
    }

    @Test
    void groupInvitation_ownerIsGroup() {
        HttpGraphQlTester admin = provisioned("owner-group-admin");
        String groupId = createGroup(admin, "Owner Group");
        Long inviteeId = getCurrentUserId(provisioned("owner-group-invitee"));
        String groupSlug = groupSlug(admin, groupId);

        admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { groupId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations {
                          owner { __typename id name slug }
                        } } } }
                        """.formatted(groupId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].owner.__typename")
                .entity(String.class)
                .isEqualTo("Group")
                .path("sendInvitations.invitations[0].owner.id")
                .entity(String.class)
                .isEqualTo(groupId)
                .path("sendInvitations.invitations[0].owner.name")
                .entity(String.class)
                .isEqualTo("Owner Group")
                .path("sendInvitations.invitations[0].owner.slug")
                .entity(String.class)
                .isEqualTo(groupSlug);
    }

    @Test
    void unlistedLeague_inviteeSeesNullOwnerBeforeAccept_andLeagueAfter() {
        HttpGraphQlTester admin = provisioned("owner-unlisted-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Hidden Org"), "Hidden League", "UNLISTED");
        HttpGraphQlTester invitee = provisioned("owner-unlisted-invitee");
        String invitationId = sendInvitation(admin, "leagueId", leagueId, getCurrentUserId(invitee));

        assertOwnerNullBeforeAccept_thenOwnerAfter(invitee, invitationId, "League", leagueId);
    }

    @Test
    void group_inviteeSeesNullOwnerBeforeAccept_andGroupAfter() {
        HttpGraphQlTester admin = provisioned("owner-group-deny-admin");
        String groupId = createGroup(admin, "Hidden Group");
        HttpGraphQlTester invitee = provisioned("owner-group-deny-invitee");
        String invitationId = sendInvitation(admin, "groupId", groupId, getCurrentUserId(invitee));

        assertOwnerNullBeforeAccept_thenOwnerAfter(invitee, invitationId, "Group", groupId);
    }

    /** The invitee's notification shows the invitation with a null owner; the accept response shows the owner. */
    private void assertOwnerNullBeforeAccept_thenOwnerAfter(
            HttpGraphQlTester invitee, String invitationId, String typename, String ownerId) {
        awaitNotificationCount(invitee, 1);
        invitee.document("""
                        query { notifications(first: 10) { edges { node {
                          ... on InvitationReceivedNotification { invitation { id owner { id } } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[0].node.invitation.id")
                .entity(String.class)
                .isEqualTo(invitationId)
                .path("notifications.edges[0].node.invitation.owner")
                .valueIsNull();

        invitee.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) {
                          ... on AcceptInvitationResponse { invitation { owner { __typename id } } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.owner.__typename")
                .entity(String.class)
                .isEqualTo(typename)
                .path("acceptInvitation.invitation.owner.id")
                .entity(String.class)
                .isEqualTo(ownerId);
    }

    @Test
    void unlistedLeague_redeemResponse_ownerIsLeague() {
        HttpGraphQlTester admin = provisioned("owner-redeem-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Redeem Org"), "Redeem League", "UNLISTED");
        String token = createInviteLinkToken(admin, "leagueId", leagueId);

        assertRedeemOwner(provisioned("owner-redeem-stranger"), token, "League", leagueId);
    }

    @Test
    void group_redeemResponse_ownerIsGroup() {
        HttpGraphQlTester admin = provisioned("owner-group-redeem-admin");
        String groupId = createGroup(admin, "Redeem Group");
        String token = createInviteLinkToken(admin, "groupId", groupId);

        assertRedeemOwner(provisioned("owner-group-redeem-stranger"), token, "Group", groupId);
    }

    @Test
    void unlistedLeague_promotedAdmin_seesOwner_viaLeagueRoles() {
        HttpGraphQlTester creator = provisioned("owner-promote-creator");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(creator);
        String leagueId =
                fixtures.createLeague(fixtures.createOrganization("Promote Org"), "Promote League", "UNLISTED");
        HttpGraphQlTester promoted = provisioned("owner-promote-member");
        Long promotedId = getCurrentUserId(promoted);
        fixtures.addMember(leagueId, promoted, promotedId);
        fixtures.promoteToAdmin(leagueId, promotedId);
        Long inviteeId = getCurrentUserId(provisioned("owner-promote-invitee"));

        promoted.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { owner { __typename id } } } } }
                        """.formatted(leagueId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].owner.__typename")
                .entity(String.class)
                .isEqualTo("League")
                .path("sendInvitations.invitations[0].owner.id")
                .entity(String.class)
                .isEqualTo(leagueId);
    }

    @Test
    void inviteLinkOwner_resolvesForAdmin() {
        HttpGraphQlTester admin = provisioned("owner-link-admin");
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Link Org"), "Link League", "UNLISTED");

        admin.document("""
                        mutation { createInviteLink(input: { owner: { leagueId: %s } }) {
                          ... on CreateInviteLinkResponse { inviteLink { owner { __typename id } } }
                        } }
                        """.formatted(leagueId))
                .execute()
                .path("createInviteLink.inviteLink.owner.__typename")
                .entity(String.class)
                .isEqualTo("League")
                .path("createInviteLink.inviteLink.owner.id")
                .entity(String.class)
                .isEqualTo(leagueId);
    }

    @Test
    void invitationUserFields_resolve() {
        HttpGraphQlTester admin = provisioned("owner-fields-admin");
        Long adminId = getCurrentUserId(admin);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String leagueId = fixtures.createLeague(fixtures.createOrganization("Fields Org"), "Fields League", "PUBLIC");
        Long inviteeId = getCurrentUserId(provisioned("owner-fields-invitee"));

        admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations {
                          invitee { id } invitedBy { id } acceptedBy { id }
                        } } } }
                        """.formatted(leagueId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].invitee.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(inviteeId))
                .path("sendInvitations.invitations[0].invitedBy.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(adminId))
                .path("sendInvitations.invitations[0].acceptedBy")
                .valueIsNull();

        admin.document("""
                        mutation { createInviteLink(input: { owner: { leagueId: %s } }) {
                          ... on CreateInviteLinkResponse { inviteLink { createdBy { id } revokedBy { id } } }
                        } }
                        """.formatted(leagueId))
                .execute()
                .path("createInviteLink.inviteLink.createdBy.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(adminId))
                .path("createInviteLink.inviteLink.revokedBy")
                .valueIsNull();
    }

    private void assertRedeemOwner(HttpGraphQlTester redeemer, String token, String typename, String ownerId) {
        redeemer.document("""
                        mutation { redeemInviteLink(input: { token: "%s" }) {
                          ... on RedeemInviteLinkResponse { alreadyMember inviteLink { owner { __typename id } } }
                        } }
                        """.formatted(token))
                .execute()
                .path("redeemInviteLink.alreadyMember")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("redeemInviteLink.inviteLink.owner.__typename")
                .entity(String.class)
                .isEqualTo(typename)
                .path("redeemInviteLink.inviteLink.owner.id")
                .entity(String.class)
                .isEqualTo(ownerId);
    }

    private String sendInvitation(HttpGraphQlTester admin, String ownerField, String ownerId, Long inviteeId) {
        return admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(ownerField, ownerId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    private String createInviteLinkToken(HttpGraphQlTester admin, String ownerField, String ownerId) {
        return admin.document("""
                        mutation { createInviteLink(input: { owner: { %s: %s } }) {
                          ... on CreateInviteLinkResponse { token }
                        } }
                        """.formatted(ownerField, ownerId))
                .execute()
                .path("createInviteLink.token")
                .entity(String.class)
                .get();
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

    private String groupSlug(HttpGraphQlTester admin, String groupId) {
        return admin.document("query { group(idOrSlug: \"%s\") { slug } }".formatted(groupId))
                .execute()
                .path("group.slug")
                .entity(String.class)
                .get();
    }
}
