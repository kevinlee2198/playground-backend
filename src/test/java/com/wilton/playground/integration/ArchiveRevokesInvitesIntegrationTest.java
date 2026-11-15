package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Archiving a League or Group revokes, in its own transaction, every invitation that is still {@code SENT} and
 * unexpired and every invite link that could still be redeemed. Archives go through the real mutations; rows are
 * read past JPA. An archive-revoked link keeps {@code revoked_by_id} null, which is how it differs from a link an
 * Admin revoked.
 */
class ArchiveRevokesInvitesIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester admin;
    private Long adminId;
    private LeagueTestFixtures leagues;

    @BeforeEach
    void setUp() {
        admin = provisioned("revoke-admin");
        adminId = getCurrentUserId(admin);
        leagues = new LeagueTestFixtures(admin);
    }

    @Test
    void archiveLeague_revokesOnlyPendingUnexpiredInvitations_andActiveLinks() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "UNLISTED");
        String otherLeagueId = leagues.createLeague(orgId, "Other", "UNLISTED");

        HttpGraphQlTester sentUser = provisioned("revoke-sent");
        Long sentUserId = getCurrentUserId(sentUser);
        HttpGraphQlTester acceptor = provisioned("revoke-acceptor");
        HttpGraphQlTester decliner = provisioned("revoke-decliner");
        Long sent = sendInvitation("leagueId", leagueId, sentUserId);
        Long overdue = sendInvitation("leagueId", leagueId, getCurrentUserId(provisioned("revoke-overdue")));
        Long accepted = sendInvitation("leagueId", leagueId, getCurrentUserId(acceptor));
        Long declined = sendInvitation("leagueId", leagueId, getCurrentUserId(decliner));
        Long otherSent = sendInvitation("leagueId", otherLeagueId, sentUserId);
        accept(acceptor, accepted);
        decline(decliner, declined);
        jdbcTemplate.update("update invitation set expires_at = now() - interval '1 hour' where id = ?", overdue);

        Long capped = createInviteLink("leagueId", leagueId, "maxUses: 5");
        Long unlimited = createInviteLink("leagueId", leagueId, "");
        Long adminRevoked = createInviteLink("leagueId", leagueId, "");
        Long expired = createInviteLink("leagueId", leagueId, "");
        Long exhausted = createInviteLink("leagueId", leagueId, "maxUses: 1");
        Long otherLink = createInviteLink("leagueId", otherLeagueId, "");
        revokeInviteLink(adminRevoked);
        jdbcTemplate.update("update invite_link set expires_at = now() - interval '1 hour' where id = ?", expired);
        jdbcTemplate.update("update invite_link set uses_remaining = 0 where id = ?", exhausted);

        // GROUP-owned rows whose owner_id equals the archived league's id: only the ownerType predicate spares them.
        Long sameIdInvitation = jdbcTemplate.queryForObject(
                """
                        insert into invitation (owner_type, owner_id, invitee_user_id, invited_by_id, role, token,
                                                expires_at)
                        values ('GROUP', ?, ?, ?, 'MEMBER', 'same-id-group-invitation', ?) returning id
                        """,
                Long.class,
                Long.parseLong(leagueId),
                sentUserId,
                adminId,
                Timestamp.from(Instant.now().plus(7, ChronoUnit.DAYS)));
        Long sameIdLink = jdbcTemplate.queryForObject("""
                        insert into invite_link (owner_type, owner_id, created_by_id, token)
                        values ('GROUP', ?, ?, 'same-id-group-link') returning id
                        """, Long.class, Long.parseLong(leagueId), adminId);

        Map<String, Object> sentBefore = row("invitation", sent);
        Map<String, Object> overdueBefore = row("invitation", overdue);
        Map<String, Object> acceptedBefore = row("invitation", accepted);
        Map<String, Object> declinedBefore = row("invitation", declined);
        Map<String, Object> adminRevokedBefore = row("invite_link", adminRevoked);

        archiveLeague(leagueId);

        Map<String, Object> sentAfter = row("invitation", sent);
        assertThat(sentAfter).containsEntry("status", "REVOKED").containsEntry("last_modified_by", adminId);
        Timestamp revokedAt = (Timestamp) sentAfter.get("last_event_at");
        assertThat(revokedAt).isAfter((Timestamp) sentBefore.get("last_event_at"));
        assertThat(row("invitation", overdue)).isEqualTo(overdueBefore);
        assertThat(row("invitation", accepted)).isEqualTo(acceptedBefore);
        assertThat(row("invitation", declined)).isEqualTo(declinedBefore);

        for (Long link : new Long[] {capped, unlimited}) {
            Map<String, Object> linkRow = row("invite_link", link);
            assertThat(linkRow.get("revoked_at")).as("link %d revoked_at", link).isEqualTo(revokedAt);
            assertThat(linkRow).containsEntry("revoked_by_id", null).containsEntry("last_modified_by", adminId);
        }
        assertThat(row("invite_link", adminRevoked)).isEqualTo(adminRevokedBefore);
        assertThat(adminRevokedBefore.get("revoked_at")).isNotNull();
        assertThat(adminRevokedBefore).containsEntry("revoked_by_id", adminId);
        assertThat(row("invite_link", expired)).containsEntry("revoked_at", null);
        assertThat(row("invite_link", exhausted)).containsEntry("revoked_at", null);

        assertThat(row("invitation", otherSent)).containsEntry("status", "SENT");
        assertThat(row("invite_link", otherLink)).containsEntry("revoked_at", null);
        assertThat(row("invitation", sameIdInvitation)).containsEntry("status", "SENT");
        assertThat(row("invite_link", sameIdLink)).containsEntry("revoked_at", null);
    }

    @Test
    void archiveGroup_revokesItsInvitationsAndLinks_andEndsSeries() {
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Pickup");
        Long invitation = sendInvitation("groupId", groupId, getCurrentUserId(provisioned("revoke-group-invitee")));
        Long link = createInviteLink("groupId", groupId, "");
        Long seriesId = Long.parseLong(groups.createGameSeries(groupId));

        admin.document("""
                        mutation { archiveGroup(groupId: "%s") { __typename } }
                        """.formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");

        assertThat(row("invitation", invitation)).containsEntry("status", "REVOKED");
        Map<String, Object> linkRow = row("invite_link", link);
        assertThat(linkRow.get("revoked_at")).isNotNull();
        assertThat(linkRow).containsEntry("revoked_by_id", null);
        // A clearing @Modifying would discard the pending series update before commit.
        assertThat(row("game_series", seriesId)).containsEntry("status", "ENDED");
        assertThat(row("casual_group", Long.parseLong(groupId))).containsEntry("status", "ARCHIVED");
    }

    /** Guard: a repeat archive returns before the revokes, so a row added in between stays pending. */
    @Test
    void archiveTwice_secondRevokesNothing() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        archiveLeague(leagueId);
        Long inviteeId = getCurrentUserId(provisioned("revoke-twice-invitee"));
        Long invitation = jdbcTemplate.queryForObject(
                """
                        insert into invitation (owner_type, owner_id, invitee_user_id, invited_by_id, role, token,
                                                expires_at)
                        values ('LEAGUE', ?, ?, ?, 'MEMBER', 'archive-twice-invitation', ?) returning id
                        """,
                Long.class,
                Long.parseLong(leagueId),
                inviteeId,
                adminId,
                Timestamp.from(Instant.now().plus(7, ChronoUnit.DAYS)));
        Long link = jdbcTemplate.queryForObject("""
                        insert into invite_link (owner_type, owner_id, created_by_id, token)
                        values ('LEAGUE', ?, ?, 'archive-twice-link') returning id
                        """, Long.class, Long.parseLong(leagueId), adminId);

        archiveLeague(leagueId);

        assertThat(row("invitation", invitation)).containsEntry("status", "SENT");
        assertThat(row("invite_link", link)).containsEntry("revoked_at", null);
    }

    @Test
    void archivedLeague_invitationListing_showsRevoked() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        Long invitation = sendInvitation("leagueId", leagueId, getCurrentUserId(provisioned("revoke-list-invitee")));
        Long link = createInviteLink("leagueId", leagueId, "");

        archiveLeague(leagueId);

        GraphQlTester.Response response =
                admin.document("""
                        query { league(idOrSlug: "%s") {
                          invitations(status: null) { edges { node { id status } } }
                          inviteLinks(includeInactive: true) { edges { node { id revokedAt revokedBy { id } } } }
                        } }
                        """.formatted(leagueId)).execute();
        response.path("league.invitations.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(String.valueOf(invitation))
                .path("league.invitations.edges[0].node.status")
                .entity(String.class)
                .isEqualTo("REVOKED")
                .path("league.inviteLinks.edges[*].node.id")
                .entityList(String.class)
                .containsExactly(String.valueOf(link))
                .path("league.inviteLinks.edges[0].node.revokedAt")
                .hasValue()
                .path("league.inviteLinks.edges[0].node.revokedBy")
                .valueIsNull();
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private Long sendInvitation(String ownerField, String ownerId, Long inviteeId) {
        return Long.parseLong(admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(ownerField, ownerId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get());
    }

    private void accept(HttpGraphQlTester invitee, Long invitationId) {
        invitee.document("""
                        mutation { acceptInvitation(input: { invitationId: %d }) {
                          ... on AcceptInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    private void decline(HttpGraphQlTester invitee, Long invitationId) {
        invitee.document("""
                        mutation { declineInvitation(invitationId: %d) {
                          ... on DeclineInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("declineInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("DECLINED");
    }

    /** {@code extraInput} is appended to the input object, e.g. {@code maxUses: 5}. */
    private Long createInviteLink(String ownerField, String ownerId, String extraInput) {
        return Long.parseLong(admin.document("""
                        mutation { createInviteLink(input: { owner: { %s: %s } %s }) {
                          ... on CreateInviteLinkResponse { inviteLink { id } }
                        } }
                        """.formatted(ownerField, ownerId, extraInput))
                .execute()
                .path("createInviteLink.inviteLink.id")
                .entity(String.class)
                .get());
    }

    private void revokeInviteLink(Long linkId) {
        admin.document("mutation { revokeInviteLink(linkId: %d) { __typename } }".formatted(linkId))
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInviteLinkResponse");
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

    /** The persisted row, read past JPA; {@code table} is always a literal in this class. */
    private Map<String, Object> row(String table, Long id) {
        return jdbcTemplate.queryForMap("select * from " + table + " where id = ?", id);
    }

    private HttpGraphQlTester provisioned(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
