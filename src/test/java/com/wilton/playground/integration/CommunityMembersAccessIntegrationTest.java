package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.league.shared.service.MembershipService.MembershipState;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.GraphQlTester;

class CommunityMembersAccessIntegrationTest extends AbstractFollowIntegrationTest {

    @Autowired
    private MembershipService membershipService;

    private Account admin;
    private Account member;
    private Account former;
    private Account stranger;
    private String league;
    private String group;
    private String organization;

    @BeforeEach
    void communities() {
        admin = account("access-admin");
        member = account("access-member");
        former = account("access-former");
        stranger = account("access-stranger");
        LeagueTestFixtures leagues = new LeagueTestFixtures(admin.tester());
        organization = leagues.createOrganization("Metro");
        leagues.addOrgAdmin(organization, member.id());
        leagues.addOrgAdmin(organization, former.id());
        mutation(former, "leaveOrganization(organizationId: %s)".formatted(organization), "");
        league = leagues.createLeague(null, "Hoops", "PUBLIC");
        leagues.addMember(league, member.tester(), member.id());
        leagues.addMember(league, former.tester(), former.id());
        leagues.removeMember(league, former.id());
        GroupTestFixtures groups = new GroupTestFixtures(admin.tester());
        group = groups.createGroup("Pickup");
        groups.addGroupMember(group, member.id());
        groups.addGroupMember(group, former.id());
        mutation(former, "leaveGroup(groupId: %s)".formatted(group), "");
    }

    @Test
    void group_isListedForItsMembers_theFormerOnesToo() {
        for (Account insider : List.of(admin, member)) {
            assertThat(groupMembers(insider.tester(), "ACTIVE")).containsExactlyInAnyOrder(admin.id(), member.id());
            assertThat(groupMembers(insider.tester(), "DEPARTED")).containsExactly(former.id());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACTIVE", "DEPARTED"})
    void group_isMissingForEverybodyElse(String status) {
        for (Account outsider : List.of(former, stranger)) {
            outsider.tester()
                    .document(groupQuery(status))
                    .execute()
                    .path("group")
                    .valueIsNull();
        }
        graphQlTester
                .document(groupQuery(status))
                .execute()
                .errors()
                .satisfy(errors -> assertThat(errors).isNotEmpty())
                .path("group")
                .valueIsNull();
    }

    @Test
    void organization_showsItsAdministratorsToEverybody_andNoFormerOnes() {
        for (GraphQlTester viewer :
                List.of(admin.tester(), member.tester(), former.tester(), stranger.tester(), graphQlTester)) {
            assertThat(viewer.document("""
                                    query { organization(id: %s) { admins(first: 10) { edges { node { user { id } } } } } }
                                    """.formatted(organization))
                            .execute()
                            .path("organization.admins.edges[*].node.user.id")
                            .entityList(Long.class)
                            .get())
                    .containsExactlyInAnyOrder(admin.id(), member.id());
        }
    }

    @ParameterizedTest
    @EnumSource(MembershipState.class)
    void theService_givesNothingAboutALeagueOrAGroup_toWhoIsNotIn(MembershipState state) {
        for (PlaygroundPrincipal outsider :
                new PlaygroundPrincipal[] {stranger.principal(), former.principal(), null}) {
            assertThat(members(CommunityKind.LEAGUE, league, state, outsider)).isEmpty();
            assertThat(members(CommunityKind.GROUP, group, state, outsider)).isEmpty();
        }
    }

    @Test
    void theService_givesTheFormerMembersOfALeague_toItsAdministratorsOnly() {
        assertThat(members(CommunityKind.LEAGUE, league, MembershipState.DEPARTED, admin.principal()))
                .containsExactly(former.id());
        assertThat(members(CommunityKind.LEAGUE, league, MembershipState.DEPARTED, member.principal()))
                .isEmpty();
        assertThat(members(CommunityKind.LEAGUE, league, MembershipState.ACTIVE, member.principal()))
                .containsExactlyInAnyOrder(admin.id(), member.id());
    }

    @Test
    void theService_givesNothing_forAnIdOfAnotherKind() {
        for (PlaygroundPrincipal viewer : new PlaygroundPrincipal[] {admin.principal(), stranger.principal(), null}) {
            for (String id : List.of(league, group)) {
                assertThat(members(CommunityKind.ORGANIZATION, id, MembershipState.ACTIVE, viewer))
                        .isEmpty();
            }
            assertThat(members(CommunityKind.LEAGUE, group, MembershipState.ACTIVE, viewer))
                    .isEmpty();
            assertThat(members(CommunityKind.GROUP, league, MembershipState.ACTIVE, viewer))
                    .isEmpty();
        }
    }

    private List<Long> members(CommunityKind kind, String id, MembershipState state, PlaygroundPrincipal viewer) {
        return membershipService
                .findMembers(kind, Long.valueOf(id), null, state, Scrollable.ofSize(10), viewer)
                .getContent()
                .stream()
                .map(Membership::getUserId)
                .toList();
    }

    private List<Long> groupMembers(GraphQlTester viewer, String status) {
        return viewer.document(groupQuery(status))
                .execute()
                .path("group.members.edges[*].node.user.id")
                .entityList(Long.class)
                .get();
    }

    private String groupQuery(String status) {
        return "query { group(id: %s) { members(first: 10, status: %s) { edges { node { user { id } } } } } }"
                .formatted(group, status);
    }
}
