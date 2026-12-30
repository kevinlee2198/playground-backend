package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GroupIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void myGroups_areTheOnesIAmIn_newestFirst_byRoleAndPage() {
        HttpGraphQlTester founder = authenticatedTester("group-mine-founder");
        provisionUser(founder);
        HttpGraphQlTester member = authenticatedTester("group-mine-member");
        provisionUser(member);
        assertThat(myGroups(member, "first: 10")).isEmpty();
        GroupTestFixtures founders = new GroupTestFixtures(founder);
        String joined = founders.createGroup("Joined");
        founders.createGroup("Of somebody else");
        String older = createGroup(member, "Older");
        String newer = createGroup(member, "Newer");
        founders.addMember(joined, member, getCurrentUserId(member));

        assertThat(myGroups(member, "first: 10")).containsExactly(newer, older, joined);
        assertThat(myGroups(member, "role: ADMIN, first: 10")).containsExactly(newer, older);
        assertThat(myGroups(member, "role: ADMIN, first: 1")).containsExactly(newer);
        assertThat(myGroups(member, "role: MEMBER, first: 10")).containsExactly(joined);
    }

    private static List<String> myGroups(HttpGraphQlTester viewer, String arguments) {
        return viewer.document("{ myGroups(%s) { edges { node { id } } } }".formatted(arguments))
                .execute()
                .path("myGroups.edges[*].node.id")
                .entityList(String.class)
                .get();
    }

    @Test
    void createGroup_atomically_createsChatRoomAndAdminMembership_thenInviteAcceptJoins() {
        HttpGraphQlTester admin = authenticatedTester("group-admin");
        provisionUser(admin);

        String groupIdStr = createGroup(admin, "Test Group");
        Long groupId = Long.parseLong(groupIdStr);

        Long chatRoomId = queryGroupChatRoomId(groupId);
        assert "COMMUNITY".equals(queryChatRoomType(chatRoomId)) : "ChatRoom must have type=COMMUNITY";
        admin.document("""
                        query { group(id: "%s") { chatRoom { id } } }
                        """.formatted(groupIdStr))
                .execute()
                .path("group.chatRoom.id")
                .entity(Long.class)
                .isEqualTo(chatRoomId);

        String creatorChatRole = queryChatRoomMemberRole(chatRoomId, getCurrentUserId(admin));
        assert "ADMIN".equals(creatorChatRole) : "Creator must be ADMIN in the group chat, got: " + creatorChatRole;

        admin.document("""
                        query { myGroups(role: ADMIN, first: 10) {
                          edges { node { id name status } }
                        } }
                        """)
                .execute()
                .path("myGroups.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(groupIdStr);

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

        invitee.document("""
                        query { group(id: "%s") {
                          id viewerMember { role }
                        } }
                        """.formatted(groupIdStr))
                .execute()
                .path("group.id")
                .entity(String.class)
                .isEqualTo(groupIdStr)
                .path("group.viewerMember.role")
                .entity(String.class)
                .isEqualTo("MEMBER");
    }

    @Test
    void member_getsChatRoom() {
        HttpGraphQlTester admin = authenticatedTester("chat-admin");
        provisionUser(admin);
        String groupIdStr = createGroup(admin, "Chat Group");

        admin.document("""
                        query { group(id: "%s") { id chatRoom { id } } }
                        """.formatted(groupIdStr))
                .execute()
                .errors()
                .verify()
                .path("group.chatRoom.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(queryGroupChatRoomId(Long.parseLong(groupIdStr))));
    }

    @Test
    void groupRead_nonMemberGetsNull_visitorIsAskedToSignIn() {
        HttpGraphQlTester admin = authenticatedTester("gate-admin");
        provisionUser(admin);
        String groupIdStr = createGroup(admin, "Gated Group");

        HttpGraphQlTester stranger = authenticatedTester("gate-stranger");
        provisionUser(stranger);
        stranger.document("""
                        query { group(id: "%s") { id } }
                        """.formatted(groupIdStr)).execute().path("group").valueIsNull();

        for (String id : List.of(groupIdStr, "999999999")) {
            graphQlTester
                    .document("""
                            query { group(id: "%s") { id } }
                            """.formatted(id))
                    .execute()
                    .errors()
                    .expect(error -> "UNAUTHORIZED".equals(error.getExtensions().get("classification")))
                    .verify()
                    .path("group")
                    .valueIsNull();
        }

        admin.document("""
                        query { group(id: "%s") { id } }
                        """.formatted(groupIdStr))
                .execute()
                .path("group.id")
                .entity(String.class)
                .isEqualTo(groupIdStr);
    }

    private String createGroup(HttpGraphQlTester tester, String name) {
        return new GroupTestFixtures(tester).createGroup(name);
    }

    private Long queryGroupChatRoomId(Long groupId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT id FROM chat_room WHERE community_id = ?")) {
                stmt.setLong(1, groupId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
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
