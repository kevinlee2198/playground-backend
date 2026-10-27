package com.wilton.playground.integration;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Integration coverage for PR 8's casual-Group GraphQL surface: createGroup atomic flow
 * (CasualGroupChatRoom + creator ADMIN membership), invitation accept creating a GroupMembership
 * via the real GroupMembershipFacade, the member-only read gate (real Cerbos policies),
 * sole-admin LastAdminError, and deterministic slug collisions.
 */
class GroupIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void createGroup_atomically_createsChatRoomAndAdminMembership_thenInviteAcceptJoins() {
        HttpGraphQlTester admin = authenticatedTester("group-admin");
        provisionUser(admin);

        // 1. Admin creates a Group — the service atomically inserts the Group, its
        //    CasualGroupChatRoom, and the creator's GroupMembership(ADMIN) + ChatRoomMember(ADMIN).
        String groupIdStr = createGroup(admin, "Test Group");
        Long groupId = Long.parseLong(groupIdStr);

        // 2. Verify the group-owned chat room was wired up in the DB (casual_group.chat_room_id
        //    → chat_room.id with discriminator CASUAL_GROUP + chat_room.group_id back-reference).
        Long chatRoomId = queryGroupChatRoomId(groupId);
        assert chatRoomId != null : "casual_group.chat_room_id must be populated post-create";
        assert "CASUAL_GROUP".equals(queryChatRoomType(chatRoomId)) : "ChatRoom must have type=CASUAL_GROUP";
        assert groupId.equals(queryChatRoomGroupId(chatRoomId)) : "ChatRoom.group_id must back-reference the Group";

        // 3. Creator has a ChatRoomMember(ADMIN) row — seeded inline in
        //    ChatRoomService.createCasualGroupChatRoom.
        String creatorChatRole = queryChatRoomMemberRole(chatRoomId, getCurrentUserId(admin));
        assert "ADMIN".equals(creatorChatRole) : "Creator must be ADMIN in the group chat, got: " + creatorChatRole;

        // 4. myGroups returns the new group with ADMIN role.
        admin.document("""
                        query { myGroups(role: ADMIN, first: 10) {
                          edges { node { id name status viewerIsAdmin } }
                        } }
                        """)
                .execute()
                .path("myGroups.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(groupIdStr)
                .path("myGroups.edges[0].node.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(true);

        // 5. Invite a second user by internal id and accept — the REAL GroupMembershipFacade
        //    (GroupMembershipServiceImpl) must now create the GroupMembership row, replacing
        //    PR 4's no-op default.
        HttpGraphQlTester invitee = authenticatedTester("group-invitee");
        provisionUser(invitee);
        Long inviteeId = getCurrentUserId(invitee);

        String invitationId = admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { groupId: %d },
                            recipients: [{ userId: %d }]
                          }) {
                            ... on SendInvitationsResponse { invitations { id } }
                          }
                        }
                        """.formatted(groupId, inviteeId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();

        invitee.document("""
                        mutation {
                          acceptInvitation(input: { invitationId: %s }) {
                            __typename
                            ... on AcceptInvitationResponse { invitation { status } }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");

        // 6. The invitee is now a member: the member-only read gate opens for them and
        //    viewerMembership reflects the MEMBER role created through the facade.
        invitee.document("""
                        query { group(idOrSlug: "%s") {
                          id viewerIsAdmin viewerMembership { role }
                        } }
                        """.formatted(groupIdStr))
                .execute()
                .path("group.id")
                .entity(String.class)
                .isEqualTo(groupIdStr)
                .path("group.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("group.viewerMembership.role")
                .entity(String.class)
                .isEqualTo("MEMBER");
    }

    @Test
    void member_getsChatRoom() {
        HttpGraphQlTester admin = authenticatedTester("chat-admin");
        provisionUser(admin);
        String groupIdStr = createGroup(admin, "Chat Group");

        admin.document("""
                        query { group(idOrSlug: "%s") { id chatRoom { id } } }
                        """.formatted(groupIdStr))
                .execute()
                .errors()
                .verify()
                .path("group.chatRoom.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(queryGroupChatRoomId(Long.parseLong(groupIdStr))));
    }

    @Test
    void nonMember_groupRead_returnsNull_memberOnlyGate() {
        HttpGraphQlTester admin = authenticatedTester("gate-admin");
        provisionUser(admin);
        String groupIdStr = createGroup(admin, "Gated Group");

        // A different authenticated user with no membership gets null — the live Cerbos `read`
        // check (group.yaml: group_member/group_admin only) is the gate, not a Java shortcut.
        HttpGraphQlTester stranger = authenticatedTester("gate-stranger");
        provisionUser(stranger);
        stranger.document("""
                        query { group(idOrSlug: "%s") { id } }
                        """.formatted(groupIdStr)).execute().path("group").valueIsNull();

        // Anonymous gets null too.
        graphQlTester
                .document("""
                        query { group(idOrSlug: "%s") { id } }
                        """.formatted(groupIdStr))
                .execute()
                .path("group")
                .valueIsNull();

        // The member still resolves it (by id and by slug).
        admin.document("""
                        query { group(idOrSlug: "%s") { id slug } }
                        """.formatted(groupIdStr))
                .execute()
                .path("group.id")
                .entity(String.class)
                .isEqualTo(groupIdStr);
    }

    @Test
    void soleAdminLeave_returnsLastAdminError() {
        HttpGraphQlTester admin = authenticatedTester("sole-admin");
        provisionUser(admin);
        String groupIdStr = createGroup(admin, "Sole Admin Group");

        admin.document("""
                        mutation {
                          leaveGroup(groupId: "%s") {
                            __typename
                            ... on LastAdminError { message groupId }
                          }
                        }
                        """.formatted(groupIdStr))
                .execute()
                .path("leaveGroup.__typename")
                .entity(String.class)
                .isEqualTo("LastAdminError")
                .path("leaveGroup.groupId")
                .entity(String.class)
                .isEqualTo(groupIdStr);
    }

    /**
     * The leave and the back-ref read happen in ONE request, so the leave's Cerbos check has already
     * memoised the pre-leave group roles on the principal — this fails unless leaveGroup clears it.
     */
    @Test
    void leaveGroup_sameRequest_membershipGroupIsNull() {
        HttpGraphQlTester admin = authenticatedTester("leave-group-admin");
        provisionUser(admin);
        String groupIdStr = createGroup(admin, "Leave Group");
        HttpGraphQlTester member = authenticatedTester("leave-group-member");
        provisionUser(member);
        joinGroup(admin, groupIdStr, member, getCurrentUserId(member));

        member.document("""
                        mutation {
                          leaveGroup(groupId: "%s") {
                            __typename
                            ... on LeaveGroupResponse { membership { id group { id } } }
                          }
                        }
                        """.formatted(groupIdStr))
                .execute()
                .path("leaveGroup.__typename")
                .entity(String.class)
                .isEqualTo("LeaveGroupResponse")
                .path("leaveGroup.membership.id")
                .hasValue()
                .path("leaveGroup.membership.group")
                .valueIsNull();
    }

    @Test
    void slugCollision_resolvesDeterministically() {
        HttpGraphQlTester admin = authenticatedTester("slug-admin");
        provisionUser(admin);

        String firstId = createGroup(admin, "Slug Clash");
        String secondId = createGroup(admin, "Slug Clash");

        String firstSlug = querySlug(admin, firstId);
        String secondSlug = querySlug(admin, secondId);
        assert "slug-clash".equals(firstSlug) : "First slug must be the plain candidate, got: " + firstSlug;
        assert "slug-clash-2".equals(secondSlug) : "Second slug must get the -2 suffix, got: " + secondSlug;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private String createGroup(HttpGraphQlTester tester, String name) {
        return tester.document("""
                        mutation {
                          createGroup(input: { name: "%s", timezone: "America/New_York" }) {
                            __typename
                            ... on CreateGroupResponse { group { id name status visibility timezone } }
                          }
                        }
                        """.formatted(name))
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get();
    }

    /** Invites {@code member} by user id and accepts, making them a group MEMBER. */
    private void joinGroup(HttpGraphQlTester admin, String groupId, HttpGraphQlTester member, Long memberUserId) {
        String invitationId = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { groupId: %s }, recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(groupId, memberUserId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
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

    private String querySlug(HttpGraphQlTester tester, String groupId) {
        return tester.document("""
                        query { group(idOrSlug: "%s") { slug } }
                        """.formatted(groupId))
                .execute()
                .path("group.slug")
                .entity(String.class)
                .get();
    }

    private Long queryGroupChatRoomId(Long groupId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT chat_room_id FROM casual_group WHERE id = ?")) {
                stmt.setLong(1, groupId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    long val = rs.getLong(1);
                    return rs.wasNull() ? null : val;
                }
            }
        });
    }

    private String queryChatRoomType(Long chatRoomId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT room_type FROM chat_room WHERE id = ?")) {
                stmt.setLong(1, chatRoomId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getString(1);
                }
            }
        });
    }

    private Long queryChatRoomGroupId(Long chatRoomId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT group_id FROM chat_room WHERE id = ?")) {
                stmt.setLong(1, chatRoomId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    long val = rs.getLong(1);
                    return rs.wasNull() ? null : val;
                }
            }
        });
    }

    private String queryChatRoomMemberRole(Long chatRoomId, Long userId) {
        return runInSession(conn -> {
            try (var stmt =
                    conn.prepareStatement("SELECT role FROM chat_room_member WHERE chat_room_id = ? AND user_id = ?")) {
                stmt.setLong(1, chatRoomId);
                stmt.setLong(2, userId);
                try (var rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return rs.getString(1);
                }
            }
        });
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection conn) throws SQLException;
    }

    private <T> T runInSession(SqlWork<T> work) {
        try (StatelessSession session = emf.unwrap(SessionFactory.class).openStatelessSession()) {
            AtomicReference<T> result = new AtomicReference<>();
            session.doWork(conn -> result.set(work.run(conn)));
            return result.get();
        }
    }
}
