package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

final class MemberTestFixtures {

    static final String LEAGUE = "league(idOrSlug: \"%s\")";
    static final String GROUP = "group(id: \"%s\")";
    static final String ORGANIZATION = "organization(id: \"%s\")";

    private MemberTestFixtures() {}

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

    static String add(String refField, String communityId, String name, UUID requestId) {
        return "addMember(in: { %s: \"%s\" }, name: \"%s\", requestId: \"%s\")"
                .formatted(refField, communityId, name, requestId);
    }

    static String addTypedName(HttpGraphQlTester admin, String refField, String communityId, String name) {
        return admin.document("mutation { " + add(refField, communityId, name, UUID.randomUUID())
                        + " { ... on AddMemberResponse { member { id } } } }")
                .execute()
                .path("addMember.member.id")
                .entity(String.class)
                .get();
    }

    static String rename(String memberId, String name) {
        return "renameMember(memberId: \"%s\", name: \"%s\")".formatted(memberId, name);
    }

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

    static String leave(String refField, String communityId) {
        return "leaveCommunity(in: { %s: \"%s\" })".formatted(refField, communityId);
    }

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
