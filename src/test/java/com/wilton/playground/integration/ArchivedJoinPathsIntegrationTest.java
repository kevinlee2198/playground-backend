package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Every way into an archived League, Group or Organization, through the real controllers, services and Cerbos:
 * the direct-add paths, sending and resending invitations, minting links, accepting an invitation and redeeming a
 * link, the {@code resolveInvite} preview and {@code Invitation.ownerArchived}. A caller who may add, or whose
 * invitation or link would otherwise work (including a former member re-using a link they redeemed), gets the
 * archived answer and nothing is written; everyone else gets the answer an active owner gives them.
 */
class ArchivedJoinPathsIntegrationTest extends AbstractIntegrationTest {

    private static final String LEAGUE_ARCHIVED_COPY = "This league is archived and isn't accepting new members.";
    private static final String GROUP_ARCHIVED_COPY = "This group is archived and isn't accepting new members.";
    private static final String OWNER_TYPE_SELECTION = "... on InvitationOwnerArchivedError { ownerType }";
    private static final String RESOLVE_INVITE = """
            query { resolveInvite(token: "%s") { ownerName kind status ownerArchived } }
            """;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** Spied to count the batched lookups behind {@code Invitation.ownerArchived}. */
    @MockitoSpyBean
    private OwnerArchiveGate ownerArchiveGate;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester stranger;
    private HttpGraphQlTester target;
    private Long targetUserId;
    private Long memberId;
    private LeagueTestFixtures leagues;
    private GroupTestFixtures groups;

    @BeforeEach
    void provisionCallers() {
        admin = provisionedTester("join-admin");
        member = provisionedTester("join-member");
        stranger = provisionedTester("join-stranger");
        target = provisionedTester("join-target");
        targetUserId = getCurrentUserId(target);
        memberId = getCurrentUserId(member);
        leagues = new LeagueTestFixtures(admin);
        groups = new GroupTestFixtures(admin);
    }

    // ============================================================================
    // League
    // ============================================================================

    @Test
    void addLeagueMember_archived_admin_returnsLeagueArchivedError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        addLeagueMember(admin, leagueId)
                .path("addLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("addLeagueMember.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("addLeagueMember.message")
                .entity(String.class)
                .isEqualTo("League " + leagueId + " is archived");
        assertThat(memberRows("league_membership", "league_id", leagueId)).isZero();
    }

    @Test
    void addLeagueMember_archived_orgAdmin_returnsLeagueArchivedError() {
        String orgId = leagues.createOrganization("Metro");
        String leagueId = leagues.createLeague(orgId, "Hoops", "UNLISTED");
        HttpGraphQlTester orgAdmin = provisionedTester("join-org-admin");
        leagues.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        addLeagueMember(orgAdmin, leagueId)
                .path("addLeagueMember.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("addLeagueMember.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
        assertThat(memberRows("league_membership", "league_id", leagueId)).isZero();
    }

    /** Guard: a stranger learns nothing from the archive. */
    @Test
    void addLeagueMember_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() {
        String orgId = leagues.createOrganization("Metro");
        String archivedLeagueId = leagues.createLeague(orgId, "Old", "UNLISTED");
        String activeLeagueId = leagues.createLeague(orgId, "Hoops", "UNLISTED");
        archive("archiveLeague(leagueId: \"%s\")".formatted(archivedLeagueId));

        Object archivedAnswer = answerOf(addLeagueMember(stranger, archivedLeagueId), "addLeagueMember");
        Object activeAnswer = answerOf(addLeagueMember(stranger, activeLeagueId), "addLeagueMember");

        assertThat(activeAnswer.toString()).contains("InsufficientLeagueRoleError");
        assertThat(archivedAnswer.toString()).isEqualTo(activeAnswer.toString());
    }

    // ============================================================================
    // Group
    // ============================================================================

    @Test
    void addGroupMember_archived_admin_returnsGroupArchivedError() {
        String groupId = groups.createGroup("Pickup");
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));

        addGroupMember(admin, groupId, "... on GroupArchivedError { groupId }")
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("addGroupMember.groupId")
                .entity(String.class)
                .isEqualTo(groupId)
                .path("addGroupMember.message")
                .entity(String.class)
                .isEqualTo("Group " + groupId + " is archived");
        assertThat(memberRows("group_membership", "group_id", groupId)).isZero();
    }

    /** Guard: a non-admin member gets the role error, archived or not. */
    @Test
    void addGroupMember_member_sameAnswerForArchivedAndActiveGroup() {
        String archivedGroupId = groups.createGroup("Old");
        String activeGroupId = groups.createGroup("Pickup");
        groups.addGroupMember(archivedGroupId, memberId);
        groups.addGroupMember(activeGroupId, memberId);
        archive("archiveGroup(groupId: \"%s\")".formatted(archivedGroupId));

        Object archivedAnswer = answerOf(addGroupMember(member, archivedGroupId, ""), "addGroupMember");
        Object activeAnswer = answerOf(addGroupMember(member, activeGroupId, ""), "addGroupMember");

        assertThat(activeAnswer.toString()).contains("InsufficientGroupRoleError");
        assertThat(archivedAnswer.toString()).isEqualTo(activeAnswer.toString());
    }

    // ============================================================================
    // Organization
    // ============================================================================

    @Test
    void addOrganizationAdmin_archived_admin_returnsOrganizationArchivedError() {
        String orgId = leagues.createOrganization("Metro");
        archive("archiveOrganization(organizationId: \"%s\")".formatted(orgId));

        addOrganizationAdmin(admin, orgId, "... on OrganizationArchivedError { organizationId }")
                .path("addOrganizationAdmin.__typename")
                .entity(String.class)
                .isEqualTo("OrganizationArchivedError")
                .path("addOrganizationAdmin.organizationId")
                .entity(String.class)
                .isEqualTo(orgId)
                .path("addOrganizationAdmin.message")
                .entity(String.class)
                .isEqualTo("Organization " + orgId + " is archived");
        assertThat(memberRows("organization_admin", "organization_id", orgId)).isZero();
    }

    /** Guard: a non-admin gets the role error, archived or not. */
    @Test
    void addOrganizationAdmin_nonAdmin_returnsInsufficientRole() {
        String archivedOrgId = leagues.createOrganization("Old");
        String activeOrgId = leagues.createOrganization("Metro");
        archive("archiveOrganization(organizationId: \"%s\")".formatted(archivedOrgId));

        Object archivedAnswer = answerOf(addOrganizationAdmin(stranger, archivedOrgId, ""), "addOrganizationAdmin");
        Object activeAnswer = answerOf(addOrganizationAdmin(stranger, activeOrgId, ""), "addOrganizationAdmin");

        assertThat(activeAnswer.toString()).contains("InsufficientOrganizationRoleError");
        assertThat(archivedAnswer.toString()).isEqualTo(activeAnswer.toString());
    }

    // ============================================================================
    // Invitation send, resend and link creation (admin side)
    // ============================================================================

    @Test
    void sendInvitations_archivedLeague_admin_returnsLeagueArchivedError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        sendInvitation(admin, "leagueId", leagueId, "... on LeagueArchivedError { leagueId }")
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("sendInvitations.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("sendInvitations.message")
                .entity(String.class)
                .isEqualTo("League " + leagueId + " is archived");
        assertThat(invitationRows("LEAGUE", leagueId)).isZero();
    }

    /** Guard: a non-admin member gets the role error for sendInvitations, archived or not. */
    @Test
    void sendInvitations_member_sameTypenameForArchivedAndActiveGroup() {
        String archivedGroupId = groups.createGroup("Old");
        String activeGroupId = groups.createGroup("Pickup");
        groups.addGroupMember(archivedGroupId, memberId);
        groups.addGroupMember(activeGroupId, memberId);
        archive("archiveGroup(groupId: \"%s\")".formatted(archivedGroupId));

        String archivedTypename = typenameOf(sendInvitation(member, "groupId", archivedGroupId, ""), "sendInvitations");
        String activeTypename = typenameOf(sendInvitation(member, "groupId", activeGroupId, ""), "sendInvitations");

        assertThat(activeTypename).isEqualTo("InsufficientGroupRoleError");
        assertThat(archivedTypename).isEqualTo(activeTypename);
    }

    /** Guard: a non-admin member gets the same resendInvitation answer for an archived and an active group. */
    @Test
    void resendInvitation_member_sameTypenameForArchivedAndActiveGroup() {
        String archivedGroupId = groups.createGroup("Old");
        String activeGroupId = groups.createGroup("Pickup");
        groups.addGroupMember(archivedGroupId, memberId);
        groups.addGroupMember(activeGroupId, memberId);
        Long archivedInvitationId = sentGroupInvitationId(archivedGroupId);
        Long activeInvitationId = sentGroupInvitationId(activeGroupId);
        archive("archiveGroup(groupId: \"%s\")".formatted(archivedGroupId));

        String archivedTypename = typenameOf(resendInvitation(member, archivedInvitationId), "resendInvitation");
        String activeTypename = typenameOf(resendInvitation(member, activeInvitationId), "resendInvitation");

        // A non-admin member cannot read the group's invitations, so it is not-found on both.
        assertThat(activeTypename).isEqualTo("InvitationNotFoundError");
        assertThat(archivedTypename).isEqualTo(activeTypename);
    }

    /** Guard: a stranger learns nothing from the archive. */
    @Test
    void sendInvitations_stranger_sameAnswerForArchivedAndActiveUnlistedLeague() {
        String orgId = leagues.createOrganization("Metro");
        String archivedLeagueId = leagues.createLeague(orgId, "Old", "UNLISTED");
        String activeLeagueId = leagues.createLeague(orgId, "Hoops", "UNLISTED");
        archive("archiveLeague(leagueId: \"%s\")".formatted(archivedLeagueId));

        Object archivedAnswer = answerOf(sendInvitation(stranger, "leagueId", archivedLeagueId, ""), "sendInvitations");
        Object activeAnswer = answerOf(sendInvitation(stranger, "leagueId", activeLeagueId, ""), "sendInvitations");

        assertThat(activeAnswer.toString()).contains("InvitationOwnerNotFoundError");
        assertThat(withoutId(archivedAnswer, archivedLeagueId)).isEqualTo(withoutId(activeAnswer, activeLeagueId));
    }

    @Test
    void createInviteLink_archivedGroup_admin_returnsGroupArchivedError() {
        String groupId = groups.createGroup("Pickup");
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));

        createInviteLink(admin, groupId, "... on GroupArchivedError { groupId }")
                .path("createInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("createInviteLink.groupId")
                .entity(String.class)
                .isEqualTo(groupId)
                .path("createInviteLink.message")
                .entity(String.class)
                .isEqualTo("Group " + groupId + " is archived");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invite_link where owner_type = 'GROUP' and owner_id = ?",
                        Integer.class,
                        Long.parseLong(groupId)))
                .isZero();
    }

    /** Guard: a non-admin member gets the role error, archived or not. */
    @Test
    void createInviteLink_member_sameAnswerForArchivedAndActiveGroup() {
        String archivedGroupId = groups.createGroup("Old");
        String activeGroupId = groups.createGroup("Pickup");
        groups.addGroupMember(archivedGroupId, memberId);
        groups.addGroupMember(activeGroupId, memberId);
        archive("archiveGroup(groupId: \"%s\")".formatted(archivedGroupId));

        Object archivedAnswer = answerOf(createInviteLink(member, archivedGroupId, ""), "createInviteLink");
        Object activeAnswer = answerOf(createInviteLink(member, activeGroupId, ""), "createInviteLink");

        assertThat(activeAnswer.toString()).contains("InsufficientGroupRoleError");
        assertThat(withoutId(archivedAnswer, archivedGroupId)).isEqualTo(withoutId(activeAnswer, activeGroupId));
    }

    @Test
    void resendInvitation_archivedLeague_returnsLeagueArchivedError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        Long invitationId = sentInvitationId(leagueId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));
        assertThat(invitationStatus(invitationId)).isEqualTo("REVOKED");

        resendInvitation(admin, invitationId)
                .path("resendInvitation.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("resendInvitation.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
        assertThat(invitationStatus(invitationId)).isEqualTo("REVOKED");
    }

    /** An owner archived before the revoke existed still holds a SENT row: resend answers archived, not REVOKED. */
    @Test
    void resendInvitation_sentRowOnLeagueArchivedWithoutRevoke_returnsLeagueArchivedError_rowStaysSent() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        Long invitationId = sentInvitationId(leagueId);
        jdbcTemplate.update("update league set status = 'ARCHIVED' where id = ?", Long.parseLong(leagueId));

        resendInvitation(admin, invitationId)
                .path("resendInvitation.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("resendInvitation.leagueId")
                .entity(String.class)
                .isEqualTo(leagueId);
        assertThat(invitationStatus(invitationId)).isEqualTo("SENT");
    }

    // ============================================================================
    // Accept and redeem (recipient and link-holder side)
    // ============================================================================

    /** The invitee of an UNLISTED league cannot read it, so the answer names the owner type only. */
    @Test
    void acceptInvitation_archivedUnlistedLeague_answerCarriesTypeAndFixedCopyOnly() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        Long invitationId = sentInvitationId(leagueId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        Map<String, Object> answer = answerMap(
                acceptInvitation(target, "invitationId: \"%d\"".formatted(invitationId), OWNER_TYPE_SELECTION),
                "acceptInvitation");

        assertThat(answer)
                .containsOnlyKeys("__typename", "message", "ownerType")
                .containsEntry("__typename", "InvitationOwnerArchivedError")
                .containsEntry("message", LEAGUE_ARCHIVED_COPY)
                .containsEntry("ownerType", "LEAGUE");
        assertThat((String) answer.get("message")).doesNotContainPattern("\\d");
        assertThat(memberRows("league_membership", "league_id", leagueId)).isZero();
        assertThat(invitationStatus(invitationId)).isEqualTo("REVOKED");
    }

    @Test
    void accept_byToken_archivedGroup_returnsInvitationOwnerArchivedError() {
        String groupId = groups.createGroup("Pickup");
        // sendInvitations refuses email recipients, so the email row is inserted directly.
        String token = "archived-group-email-token";
        Long invitationId = jdbcTemplate.queryForObject(
                "insert into invitation (owner_type, owner_id, email, invited_by_id, role, token, expires_at)"
                        + " values ('GROUP', ?, 'join-email@example.com', ?, 'MEMBER', ?, ?) returning id",
                Long.class,
                Long.parseLong(groupId),
                getCurrentUserId(admin),
                token,
                Instant.now().plus(7, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC));
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));
        HttpGraphQlTester recipient =
                authenticatedTester("join-email-recipient", "join-email-recipient", "join-email@example.com", true);
        provisionUser(recipient);

        acceptInvitation(recipient, "token: \"%s\"".formatted(token), OWNER_TYPE_SELECTION)
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationOwnerArchivedError")
                .path("acceptInvitation.ownerType")
                .entity(String.class)
                .isEqualTo("GROUP")
                .path("acceptInvitation.message")
                .entity(String.class)
                .isEqualTo(GROUP_ARCHIVED_COPY);
        assertThat(invitationStatus(invitationId)).isEqualTo("REVOKED");
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from group_membership where group_id = ? and user_id = ?",
                        Integer.class,
                        Long.parseLong(groupId),
                        getCurrentUserId(recipient)))
                .isZero();
    }

    /** Guard against over-disclosure: an expired invitation keeps today's answer on an archived owner. */
    @Test
    void accept_expiredInvitation_archivedLeague_returnsInvitationExpiredError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        Long invitationId = sentInvitationId(leagueId);
        jdbcTemplate.update("update invitation set expires_at = now() - interval '1 hour' where id = ?", invitationId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        acceptInvitation(target, "invitationId: \"%d\"".formatted(invitationId), "")
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationExpiredError");
    }

    @Test
    void redeem_archivedLeague_returnsInvitationOwnerArchivedError_noMembershipNoPlayer() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String token = leagues.createInviteLinkToken("leagueId", leagueId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        Map<String, Object> answer =
                answerMap(redeemInviteLink(target, token, OWNER_TYPE_SELECTION), "redeemInviteLink");

        assertThat(answer)
                .containsOnlyKeys("__typename", "message", "ownerType")
                .containsEntry("__typename", "InvitationOwnerArchivedError")
                .containsEntry("message", LEAGUE_ARCHIVED_COPY)
                .containsEntry("ownerType", "LEAGUE");
        assertThat(memberRows("league_membership", "league_id", leagueId)).isZero();
        assertThat(memberRows("league_player", "league_id", leagueId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from invite_link_redemption where user_id = ?", Integer.class, targetUserId))
                .isZero();
    }

    /** Guard against over-disclosure: a link an Admin revoked keeps today's answer on an archived owner. */
    @Test
    void redeem_adminRevokedLink_archivedLeague_returnsInviteLinkRevokedError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String token = leagues.createInviteLinkToken("leagueId", leagueId);
        Long linkId = jdbcTemplate.queryForObject("select id from invite_link where token = ?", Long.class, token);
        admin.document("mutation { revokeInviteLink(linkId: \"%d\") { __typename } }".formatted(linkId))
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInviteLinkResponse");
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        redeemInviteLink(target, token, "")
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InviteLinkRevokedError");
    }

    /** Guard against over-disclosure: an expired link keeps today's answer on an archived owner. */
    @Test
    void redeem_expiredLink_archivedGroup_returnsInviteLinkExpiredError() {
        String groupId = groups.createGroup("Pickup");
        String token = leagues.createInviteLinkToken("groupId", groupId);
        jdbcTemplate.update("update invite_link set expires_at = now() - interval '1 hour' where token = ?", token);
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));

        redeemInviteLink(target, token, "")
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InviteLinkExpiredError");
    }

    /** Guard against over-disclosure: a used-up link keeps today's answer, so the gate stays below exhausted. */
    @Test
    void redeem_exhaustedLink_archivedLeague_returnsInviteLinkExhaustedError() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String token = leagues.createInviteLinkToken("leagueId", leagueId);
        jdbcTemplate.update("update invite_link set max_uses = 1, uses_remaining = 0 where token = ?", token);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        redeemInviteLink(target, token, "")
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InviteLinkExhaustedError");
    }

    /** Someone who redeemed the link and then left is told the group is archived. */
    @Test
    void redeem_formerMemberReRedeems_archivedGroup_returnsInvitationOwnerArchivedError() {
        String groupId = groups.createGroup("Pickup");
        String token = leagues.createInviteLinkToken("groupId", groupId);
        redeemInviteLink(target, token, "")
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RedeemInviteLinkResponse");
        target.document("mutation { leaveGroup(groupId: \"%s\") { __typename } }".formatted(groupId))
                .execute()
                .path("leaveGroup.__typename")
                .entity(String.class)
                .isEqualTo("LeaveGroupResponse");
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));
        int redemptionsBefore = redemptionRows();

        redeemInviteLink(target, token, OWNER_TYPE_SELECTION)
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("InvitationOwnerArchivedError")
                .path("redeemInviteLink.ownerType")
                .entity(String.class)
                .isEqualTo("GROUP")
                .path("redeemInviteLink.message")
                .entity(String.class)
                .isEqualTo(GROUP_ARCHIVED_COPY);
        assertThat(redemptionRows()).isEqualTo(redemptionsBefore);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from group_membership"
                                + " where group_id = ? and user_id = ? and departed_at is not null",
                        Integer.class,
                        Long.parseLong(groupId),
                        targetUserId))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                        "select count(*) from group_membership"
                                + " where group_id = ? and user_id = ? and departed_at is null",
                        Integer.class,
                        Long.parseLong(groupId),
                        targetUserId))
                .isZero();
    }

    /** A current member re-visiting the link after the archive revoked it still gets alreadyMember. */
    @Test
    void redeem_currentGroupMemberReVisits_archivedGroup_returnsAlreadyMember() {
        String groupId = groups.createGroup("Pickup");
        String token = leagues.createInviteLinkToken("groupId", groupId);
        redeemInviteLink(target, token, "")
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RedeemInviteLinkResponse");
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));
        int redemptionsBefore = redemptionRows();

        target.document("""
                        mutation { redeemInviteLink(input: { token: "%s" }) {
                          __typename
                          ... on RedeemInviteLinkResponse { alreadyMember }
                        } }
                        """.formatted(token))
                .execute()
                .path("redeemInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RedeemInviteLinkResponse")
                .path("redeemInviteLink.alreadyMember")
                .entity(Boolean.class)
                .isEqualTo(true);
        assertThat(redemptionRows()).isEqualTo(redemptionsBefore);
    }

    // ============================================================================
    // resolveInvite (anonymous landing-page preview)
    // ============================================================================

    @Test
    void resolveInvite_linkRevokedByArchive_returnsOwnerArchivedTrue() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String token = leagues.createInviteLinkToken("leagueId", leagueId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        graphQlTester
                .document(RESOLVE_INVITE.formatted(token))
                .execute()
                .path("resolveInvite.ownerArchived")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("resolveInvite.status")
                .entity(String.class)
                .isEqualTo("REVOKED")
                .path("resolveInvite.kind")
                .entity(String.class)
                .isEqualTo("INVITE_LINK")
                .path("resolveInvite.ownerName")
                .entity(String.class)
                .isEqualTo("Hoops");
    }

    /** Guard against over-disclosure: a link an Admin revoked stays null, archived owner or not. */
    @Test
    void resolveInvite_adminRevokedLink_archivedLeague_isNull() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        String token = leagues.createInviteLinkToken("leagueId", leagueId);
        Long linkId = jdbcTemplate.queryForObject("select id from invite_link where token = ?", Long.class, token);
        admin.document("mutation { revokeInviteLink(linkId: \"%d\") { __typename } }".formatted(linkId))
                .execute()
                .path("revokeInviteLink.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInviteLinkResponse");
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        graphQlTester
                .document(RESOLVE_INVITE.formatted(token))
                .execute()
                .path("resolveInvite")
                .valueIsNull();
    }

    // ============================================================================
    // Invitation.ownerArchived (the invitee's and the admin's in-app view)
    // ============================================================================

    /** The invitee of an UNLISTED league cannot read it: the archive revoke shows, owner stays null. */
    @Test
    void invitee_notificationInvitation_archiveRevoked_ownerArchivedTrue_ownerStaysNull() {
        String leagueId = leagues.createLeague(leagues.createOrganization("Metro"), "Hoops", "UNLISTED");
        Long invitationId = sentInvitationId(leagueId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueId));

        Map<String, Object> invitation =
                receivedInvitations(target, invitationId).get(invitationId);

        assertThat(invitation).containsEntry("status", "REVOKED").containsEntry("ownerArchived", true);
        assertThat(invitation.get("owner")).isNull();
    }

    /** Guard against over-disclosure: DECLINED and EXPIRED invitations read false on an archived owner. */
    @Test
    void ownerArchived_isFalseForDeclinedAndExpired() {
        String orgId = leagues.createOrganization("Metro");
        String declinedLeagueId = leagues.createLeague(orgId, "Declined", "UNLISTED");
        String expiredLeagueId = leagues.createLeague(orgId, "Expired", "UNLISTED");
        Long declinedId = sentInvitationId(declinedLeagueId);
        Long expiredId = sentInvitationId(expiredLeagueId);
        target.document("mutation { declineInvitation(invitationId: \"%d\") { __typename } }".formatted(declinedId))
                .execute()
                .path("declineInvitation.__typename")
                .entity(String.class)
                .isEqualTo("DeclineInvitationResponse");
        jdbcTemplate.update("update invitation set expires_at = now() - interval '1 hour' where id = ?", expiredId);
        archive("archiveLeague(leagueId: \"%s\")".formatted(declinedLeagueId));
        archive("archiveLeague(leagueId: \"%s\")".formatted(expiredLeagueId));

        Map<Long, Map<String, Object>> invitations = receivedInvitations(target, declinedId, expiredId);

        assertThat(invitations.get(declinedId))
                .containsEntry("status", "DECLINED")
                .containsEntry("ownerArchived", false);
        assertThat(invitations.get(expiredId)).containsEntry("ownerArchived", false);
    }

    /**
     * An Admin-revoked invitation reads true on an archived owner, the accepted one-bit overlap with the archive's
     * own revoke (the recipient is told the owner is archived either way); an ACCEPTED one reads false.
     */
    @Test
    void ownerArchived_adminRevokedIsTrue_acceptedIsFalse() {
        String orgId = leagues.createOrganization("Metro");
        String revokedLeagueId = leagues.createLeague(orgId, "Revoked", "UNLISTED");
        String acceptedLeagueId = leagues.createLeague(orgId, "Accepted", "UNLISTED");
        Long revokedId = sentInvitationId(revokedLeagueId);
        Long acceptedId = sentInvitationId(acceptedLeagueId);
        admin.document("mutation { revokeInvitation(invitationId: \"%d\") { __typename } }".formatted(revokedId))
                .execute()
                .path("revokeInvitation.__typename")
                .entity(String.class)
                .isEqualTo("RevokeInvitationResponse");
        acceptInvitation(target, "invitationId: \"%d\"".formatted(acceptedId), "")
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptInvitationResponse");
        archive("archiveLeague(leagueId: \"%s\")".formatted(revokedLeagueId));
        archive("archiveLeague(leagueId: \"%s\")".formatted(acceptedLeagueId));

        Map<Long, Map<String, Object>> invitations = receivedInvitations(target, revokedId, acceptedId);

        assertThat(invitations.get(revokedId))
                .containsEntry("status", "REVOKED")
                .containsEntry("ownerArchived", true);
        assertThat(invitations.get(acceptedId))
                .containsEntry("status", "ACCEPTED")
                .containsEntry("ownerArchived", false);
    }

    @Test
    void admin_invitationsListing_ownerArchivedPerRow_activeLeagueFalse() {
        String orgId = leagues.createOrganization("Metro");
        String activeLeagueId = leagues.createLeague(orgId, "Active", "UNLISTED");
        String oldLeagueId = leagues.createLeague(orgId, "Old", "UNLISTED");
        Long activeInvitationId = sentInvitationId(activeLeagueId);
        Long oldInvitationId = sentInvitationId(oldLeagueId);
        // Archived without the revoke: the invitation is still SENT.
        jdbcTemplate.update("update league set status = 'ARCHIVED' where id = ?", Long.parseLong(oldLeagueId));

        assertThat(listedOwnerArchived(activeLeagueId, activeInvitationId)).isFalse();
        assertThat(listedOwnerArchived(oldLeagueId, oldInvitationId)).isTrue();
    }

    /** Several invitations over both owner types resolve with one lookup per owner type, not one per row. */
    @Test
    void ownerArchived_listOfInvitationsAcrossOwners_oneLookupPerOwnerType() {
        String orgId = leagues.createOrganization("Metro");
        String leagueOne = leagues.createLeague(orgId, "One", "UNLISTED");
        String leagueTwo = leagues.createLeague(orgId, "Two", "UNLISTED");
        String groupId = groups.createGroup("Pickup");
        Long leagueOneInvitation = sentInvitationId(leagueOne);
        Long leagueTwoInvitation = sentInvitationId(leagueTwo);
        Long groupInvitation = sendInvitation(
                        admin, "groupId", groupId, "... on SendInvitationsResponse { invitations { id } }")
                .path("sendInvitations.invitations[0].id")
                .entity(Long.class)
                .get();
        archive("archiveLeague(leagueId: \"%s\")".formatted(leagueOne));
        archive("archiveGroup(groupId: \"%s\")".formatted(groupId));
        clearInvocations(ownerArchiveGate);

        Map<Long, Map<String, Object>> invitations =
                receivedInvitations(target, leagueOneInvitation, leagueTwoInvitation, groupInvitation);

        assertThat(invitations.get(leagueOneInvitation)).containsEntry("ownerArchived", true);
        assertThat(invitations.get(leagueTwoInvitation)).containsEntry("ownerArchived", false);
        assertThat(invitations.get(groupInvitation)).containsEntry("ownerArchived", true);
        verify(ownerArchiveGate)
                .archivedIds(OwnerType.LEAGUE, Set.of(Long.parseLong(leagueOne), Long.parseLong(leagueTwo)));
        verify(ownerArchiveGate).archivedIds(OwnerType.GROUP, Set.of(Long.parseLong(groupId)));
        verify(ownerArchiveGate, times(2)).archivedIds(any(), any());
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    /**
     * The target's received-invitation notifications, with the invitation's archive fields, keyed by invitation id.
     * The notifications are written by an async after-commit listener, so this polls (5 s, as
     * {@code awaitNotificationCount} does) until every expected invitation id is present.
     */
    private Map<Long, Map<String, Object>> receivedInvitations(HttpGraphQlTester invitee, Long... expectedIds) {
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(200))
                .alias("invitation notifications for " + List.of(expectedIds))
                .untilAsserted(() -> {
                    byId.clear();
                    byId.putAll(readReceivedInvitations(invitee));
                    assertThat(byId.keySet()).containsAll(List.of(expectedIds));
                });
        return byId;
    }

    private Map<Long, Map<String, Object>> readReceivedInvitations(HttpGraphQlTester invitee) {
        List<Map<String, Object>> rows = invitee.document("""
                        query { notifications(first: 50) { edges { node {
                          ... on InvitationReceivedNotification { invitation { id status ownerArchived owner { id } } }
                        } } } }
                        """)
                .execute()
                .path("notifications.edges[*].node.invitation")
                .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
        Map<Long, Map<String, Object>> byId = new HashMap<>();
        for (Map<String, Object> row : rows) {
            byId.put(Long.valueOf((String) row.get("id")), row);
        }
        return byId;
    }

    private boolean listedOwnerArchived(String leagueId, Long invitationId) {
        List<Map<String, Object>> rows = admin.document("""
                        query { league(idOrSlug: "%s") { invitations { edges { node { id ownerArchived } } } } }
                        """.formatted(leagueId))
                .execute()
                .path("league.invitations.edges[*].node")
                .entityList(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("id", String.valueOf(invitationId));
        return (Boolean) rows.getFirst().get("ownerArchived");
    }

    /**
     * {@code input} is the body of {@code AcceptInvitationInput}, e.g. {@code token: "..."}. The guards pass no
     * {@code extraSelection}, so they also run against a schema without {@code InvitationOwnerArchivedError}.
     */
    private GraphQlTester.Response acceptInvitation(HttpGraphQlTester caller, String input, String extraSelection) {
        return caller.document("""
                        mutation { acceptInvitation(input: { %s }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(input, extraSelection)).execute();
    }

    private GraphQlTester.Response redeemInviteLink(HttpGraphQlTester caller, String token, String extraSelection) {
        return caller.document("""
                        mutation { redeemInviteLink(input: { token: "%s" }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(token, extraSelection)).execute();
    }

    private Map<String, Object> answerMap(GraphQlTester.Response response, String mutation) {
        return response.path(mutation)
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();
    }

    private GraphQlTester.Response sendInvitation(
            HttpGraphQlTester caller, String ownerField, String ownerId, String extraSelection) {
        return caller.document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: "%s" }, recipients: [{ userId: "%d" }]
                        }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(ownerField, ownerId, targetUserId, extraSelection))
                .execute();
    }

    private GraphQlTester.Response createInviteLink(HttpGraphQlTester caller, String groupId, String extraSelection) {
        return caller.document("""
                        mutation { createInviteLink(input: { owner: { groupId: "%s" } }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(groupId, extraSelection)).execute();
    }

    private GraphQlTester.Response resendInvitation(HttpGraphQlTester caller, Long invitationId) {
        return caller.document("""
                        mutation { resendInvitation(invitationId: "%d") {
                          __typename
                          ... on LeagueArchivedError { leagueId }
                        } }
                        """.formatted(invitationId)).execute();
    }

    private Long sentGroupInvitationId(String groupId) {
        return sendInvitation(admin, "groupId", groupId, "... on SendInvitationsResponse { invitations { id } }")
                .path("sendInvitations.invitations[0].id")
                .entity(Long.class)
                .get();
    }

    private String typenameOf(GraphQlTester.Response response, String mutation) {
        return response.path(mutation + ".__typename").entity(String.class).get();
    }

    /** Sends one invitation to the target user while the league is active. */
    private Long sentInvitationId(String leagueId) {
        return sendInvitation(admin, "leagueId", leagueId, "... on SendInvitationsResponse { invitations { id } }")
                .path("sendInvitations.invitations[0].id")
                .entity(Long.class)
                .get();
    }

    private String invitationStatus(Long invitationId) {
        return jdbcTemplate.queryForObject("select status from invitation where id = ?", String.class, invitationId);
    }

    private int redemptionRows() {
        return jdbcTemplate.queryForObject(
                "select count(*) from invite_link_redemption where user_id = ?", Integer.class, targetUserId);
    }

    private int invitationRows(String ownerType, String ownerId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from invitation where owner_type = ? and owner_id = ?",
                Integer.class,
                ownerType,
                Long.parseLong(ownerId));
    }

    /**
     * The answer's fields with the owner id masked in {@code message} only, so two owners' answers can be compared
     * for equality. The id must appear in the message exactly once as a whole number; any other field is kept as is.
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> withoutId(Object answer, String ownerId) {
        Map<String, Object> fields = new LinkedHashMap<>((Map<String, Object>) answer);
        String message = (String) fields.get("message");
        String masked = message.replaceAll("(?<!\\d)" + Pattern.quote(ownerId) + "(?!\\d)", "<id>");
        assertThat(masked).as("owner id %s in message '%s'", ownerId, message).containsOnlyOnce("<id>");
        fields.put("message", masked);
        return fields;
    }

    private GraphQlTester.Response addLeagueMember(HttpGraphQlTester caller, String leagueId) {
        return caller.document("""
                        mutation { addLeagueMember(input: {
                          leagueId: "%s", recipient: { userId: "%d" }
                        }) {
                          __typename
                          ... on Error { message }
                          ... on LeagueArchivedError { leagueId }
                        } }
                        """.formatted(leagueId, targetUserId)).execute();
    }

    /**
     * {@code extraSelection} is spread into the result union. The guards pass none, so they also run against a
     * schema whose {@code AddGroupMemberResult} lacks {@code GroupArchivedError}.
     */
    private GraphQlTester.Response addGroupMember(HttpGraphQlTester caller, String groupId, String extraSelection) {
        return caller.document("""
                        mutation { addGroupMember(input: {
                          groupId: "%s", recipient: { userId: "%d" }
                        }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(groupId, targetUserId, extraSelection))
                .execute();
    }

    private GraphQlTester.Response addOrganizationAdmin(HttpGraphQlTester caller, String orgId, String extraSelection) {
        return caller.document("""
                        mutation { addOrganizationAdmin(input: {
                          organizationId: "%s", recipient: { userId: "%d" }
                        }) {
                          __typename
                          ... on Error { message }
                          %s
                        } }
                        """.formatted(orgId, targetUserId, extraSelection))
                .execute();
    }

    private Object answerOf(GraphQlTester.Response response, String mutation) {
        return response.path(mutation).entity(Object.class).get();
    }

    private void archive(String archiveCall) {
        admin.document("mutation { " + archiveCall + " { __typename } }")
                .execute()
                .path(archiveCall.substring(0, archiveCall.indexOf('(')) + ".__typename")
                .entity(String.class)
                .satisfies(
                        typename -> assertThat(typename).startsWith("Archive").endsWith("Response"));
    }

    /** Rows for the owner, read past the GraphQL layer; {@code table} and {@code column} are literals here. */
    private int memberRows(String table, String column, String ownerId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ? and user_id = ?",
                Integer.class,
                Long.parseLong(ownerId),
                targetUserId);
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }
}
