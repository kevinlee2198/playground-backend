package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class MemberTestFixtures {

    static final String LEAGUE = "league(idOrSlug: \"%s\")";
    static final String GROUP = "group(id: \"%s\")";
    static final String ORGANIZATION = "organization(id: \"%s\")";

    private MemberTestFixtures() {}

    /** @param refField leagueId or groupId */
    static String invite(HttpGraphQlTester admin, String refField, String communityId, Long userId) {
        return admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { %s: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(refField, communityId, userId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
    }

    /** @param refField leagueId or groupId */
    static void join(
            HttpGraphQlTester admin, String refField, String communityId, HttpGraphQlTester member, Long userId) {
        String invitationId = invite(admin, refField, communityId, userId);
        member.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) {
                          ... on AcceptInvitationResponse { invitation { status } }
                        } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    /**
     * @param viewer somebody who is in, too
     * @param community {@link #LEAGUE}, {@link #GROUP} or {@link #ORGANIZATION}
     */
    static String memberId(GraphQlTester viewer, String community, String communityId, Long userId) {
        return viewer.document("""
                        { community: %s { members(first: 100) { edges { node { id person { user { id } } } } } } }
                        """.formatted(community.formatted(communityId)))
                .execute()
                .path("community.members.edges[?(@.node.person.user.id == '%d')].node.id".formatted(userId))
                .entityList(String.class)
                .hasSize(1)
                .get()
                .getFirst();
    }

    static String changeRole(String memberId, String role) {
        return "changeMemberRole(memberId: \"%s\", role: %s)".formatted(memberId, role);
    }

    static String remove(String memberId) {
        return "removeMember(memberId: \"%s\")".formatted(memberId);
    }

    /** @param refField leagueId, groupId or organizationId */
    static String leave(String refField, String communityId) {
        return "leaveCommunity(in: { %s: \"%s\" })".formatted(refField, communityId);
    }

    /** The type of the answer to one mutation. */
    static String answer(GraphQlTester caller, String call) {
        return caller.document("mutation { " + call + " { __typename } }")
                .execute()
                .path(call.substring(0, call.indexOf('(')) + ".__typename")
                .entity(String.class)
                .get();
    }

    static void does(GraphQlTester caller, String call) {
        assertThat(answer(caller, call)).endsWith("Response");
    }
}
