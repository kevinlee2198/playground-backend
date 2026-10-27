package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * {@code League.members} enforces {@code league_membership.yaml}: the roster is visible to league members and
 * admins only (empty otherwise), and departed rows plus {@code departedAt} / {@code departureReason} /
 * {@code invitedBy} are league-admin only ({@code list_departed}).
 */
class LeagueMembersAccessIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private LeaguePermissionContext leaguePermissionContext;

    private HttpGraphQlTester admin;
    private HttpGraphQlTester member;
    private HttpGraphQlTester orgAdmin;
    private HttpGraphQlTester stranger;
    private Long adminId;
    private Long memberId;
    private Long removedId;
    private String orgId;
    private String leagueId;

    @BeforeEach
    void seedLeague() {
        admin = provisionedTester("members-admin");
        member = provisionedTester("members-member");
        orgAdmin = provisionedTester("members-org-admin");
        stranger = provisionedTester("members-stranger");
        HttpGraphQlTester removed = provisionedTester("members-removed");
        adminId = getCurrentUserId(admin);
        memberId = getCurrentUserId(member);
        removedId = getCurrentUserId(removed);

        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        orgId = fixtures.createOrganization("Members Org");
        leagueId = fixtures.createLeague(orgId, "Open", "PUBLIC");
        fixtures.addMember(leagueId, member, memberId);
        fixtures.addMember(leagueId, removed, removedId);
        fixtures.removeMember(leagueId, removedId);
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));
    }

    @Test
    void anonymousOnPublicLeague_membersEmpty() {
        members(graphQlTester, "")
                .path("league.members.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void stranger_membersEmpty() {
        members(stranger, "")
                .path("league.members.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void member_seesActiveMembers_butDepartedFieldsNullAndInvitedByNull() {
        GraphQlTester.Response response = members(member, "");
        response.path("league.members.edges[*].node.user.id")
                .entityList(String.class)
                .containsExactly(adminId.toString(), memberId.toString());
        for (int i = 0; i < 2; i++) {
            String node = "league.members.edges[%d].node.".formatted(i);
            response.path(node + "departedAt")
                    .valueIsNull()
                    .path(node + "departureReason")
                    .valueIsNull()
                    .path(node + "invitedBy")
                    .valueIsNull();
        }
    }

    @Test
    void member_requestingDeparted_getsEmpty() {
        members(member, ", status: DEPARTED")
                .path("league.members.edges")
                .entityList(Object.class)
                .hasSize(0);
    }

    @Test
    void orgAdmin_seesDepartedRowsWithReason() {
        members(orgAdmin, ", status: DEPARTED")
                .path("league.members.edges[*].node.user.id")
                .entityList(String.class)
                .containsExactly(removedId.toString())
                .path("league.members.edges[0].node.departureReason")
                .entity(String.class)
                .isEqualTo("REMOVED")
                .path("league.members.edges[0].node.departedAt")
                .hasValue()
                .path("league.members.edges[0].node.invitedBy.id")
                .entity(String.class)
                .isEqualTo(adminId.toString());
    }

    @Test
    void listDepartedPolicy_allowsLeagueAdminDeniesMember() {
        PermissionResource resource =
                leaguePermissionContext.leagueMembershipOwnerResource(Long.parseLong(leagueId), Long.parseLong(orgId));

        assertThat(leaguePermissionContext.isAllowed(
                        principal(adminId, "members-admin"), resource, PlaygroundResourceAction.LIST_DEPARTED))
                .isTrue();
        assertThat(leaguePermissionContext.isAllowed(
                        principal(memberId, "members-member"), resource, PlaygroundResourceAction.LIST_DEPARTED))
                .isFalse();
    }

    private GraphQlTester.Response members(GraphQlTester tester, String extraArgs) {
        return tester.document("""
                        query { league(idOrSlug: "%s") { members(first: 10%s) { edges { node {
                          id user { id } role departedAt departureReason invitedBy { id }
                        } } } } }
                        """.formatted(leagueId, extraArgs)).execute();
    }

    private HttpGraphQlTester provisionedTester(String keycloakSub) {
        HttpGraphQlTester tester = authenticatedTester(keycloakSub);
        provisionUser(tester);
        return tester;
    }

    private static PlaygroundPrincipal principal(Long id, String username) {
        return new PlaygroundPrincipal(
                id,
                username,
                username + "@example.com",
                "First",
                "Last",
                username,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }
}
