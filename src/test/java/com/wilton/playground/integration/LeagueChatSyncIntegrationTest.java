package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.awaitility.Awaitility;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * PR 11 chat sync: league / group membership changes are mirrored onto the aggregate's chat room by
 * {@code LeagueChatRoomSyncListener} after commit. Every scenario ends by asserting no event
 * publication is left incomplete — the base-class cleanup would otherwise hide a throwing listener.
 */
class LeagueChatSyncIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void leagueMembership_inviteAcceptPromoteDemoteRemove_mirroredOntoChatRoom() {
        HttpGraphQlTester admin = authenticatedTester("sync-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Sync League");
        Long chatRoomId = leagueChatRoomId(leagueId);

        HttpGraphQlTester member = authenticatedTester("sync-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);

        inviteAndAccept(admin, member, leagueId, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        expectTypename(admin, "promoteToLeagueAdmin", leagueId, memberId, "PromoteToLeagueAdminResponse");
        awaitChatRole(chatRoomId, memberId, "ADMIN");

        expectTypename(admin, "demoteFromLeagueAdmin", leagueId, memberId, "DemoteFromLeagueAdminResponse");
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        expectTypename(admin, "removeLeagueMember", leagueId, memberId, "RemoveLeagueMemberResponse");
        awaitChatRole(chatRoomId, memberId, null);

        awaitNoIncompletePublications();
    }

    @Test
    void leaveLeague_removesChatRoomMember() {
        HttpGraphQlTester admin = authenticatedTester("leave-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Leave League");
        Long chatRoomId = leagueChatRoomId(leagueId);

        HttpGraphQlTester member = authenticatedTester("leave-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);
        inviteAndAccept(admin, member, leagueId, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        member.document("""
                        mutation { leaveLeague(leagueId: "%d") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("leaveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeaveLeagueResponse");
        awaitChatRole(chatRoomId, memberId, null);

        awaitNoIncompletePublications();
    }

    @Test
    void leagueMember_leavingLeagueChatRoomManually_returnsManagedChatRoomError() {
        HttpGraphQlTester admin = authenticatedTester("managed-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Managed League");
        Long chatRoomId = leagueChatRoomId(leagueId);

        HttpGraphQlTester member = authenticatedTester("managed-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);
        inviteAndAccept(admin, member, leagueId, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        member.document("""
                        mutation { leaveChatRoom(input: { chatRoomId: %d }) { __typename } }
                        """.formatted(chatRoomId))
                .execute()
                .path("leaveChatRoom.__typename")
                .entity(String.class)
                .isEqualTo("ManagedChatRoomError");
        assertThat(chatRole(chatRoomId, memberId)).isEqualTo("MEMBER");

        awaitNoIncompletePublications();
    }

    @Test
    void chatRooms_listsManagedLeagueRoomAsGroupChatRoom() {
        HttpGraphQlTester admin = authenticatedTester("list-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Listed League");
        Long chatRoomId = leagueChatRoomId(leagueId);

        HttpGraphQlTester member = authenticatedTester("list-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);
        inviteAndAccept(admin, member, leagueId, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        // A managed room used to convert to null, which null-bubbled the whole response to the Query root.
        member.document("""
                        query { chatRooms(first: 20) { edges { node { __typename id } } } }
                        """)
                .execute()
                .errors()
                .verify()
                .path("chatRooms.edges[?(@.node.id == '%d')].node.__typename".formatted(chatRoomId))
                .entityList(String.class)
                .containsExactly("GroupChatRoom");

        awaitNoIncompletePublications();
    }

    @Test
    void groupMembership_addAndRemove_mirroredOntoChatRoom() {
        HttpGraphQlTester admin = authenticatedTester("group-sync-admin");
        provisionUser(admin);
        Long groupId = Long.parseLong(admin.document("""
                        mutation {
                          createGroup(input: { name: "Sync Group", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get());
        Long chatRoomId = groupChatRoomId(groupId);

        HttpGraphQlTester member = authenticatedTester("group-sync-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);

        admin.document("""
                        mutation {
                          addGroupMember(input: { groupId: %d, recipient: { userId: %d } }) { __typename }
                        }
                        """.formatted(groupId, memberId))
                .execute()
                .path("addGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("AddGroupMemberResponse");
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        admin.document("""
                        mutation {
                          removeGroupMember(input: { groupId: %d, userId: %d }) { __typename }
                        }
                        """.formatted(groupId, memberId))
                .execute()
                .path("removeGroupMember.__typename")
                .entity(String.class)
                .isEqualTo("RemoveGroupMemberResponse");
        awaitChatRole(chatRoomId, memberId, null);

        awaitNoIncompletePublications();
    }

    // -------------------------------------------------------------------------
    // Helpers — GraphQL
    // -------------------------------------------------------------------------

    private Long createLeague(HttpGraphQlTester admin, String name) {
        String orgId = admin.document("""
                        mutation { createOrganization(input: { name: "%s Org" }) {
                          ... on CreateOrganizationResponse { organization { id } }
                        } }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
        return Long.parseLong(admin.document("""
                        mutation { createLeague(input: {
                          organizationId: %s, name: "%s",
                          sportType: BASKETBALL, visibility: PUBLIC, timezone: "America/New_York",
                          gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } }
                        }) {
                          ... on CreateLeagueResponse { league { id } }
                        } }
                        """.formatted(orgId, name))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get());
    }

    @Test
    void archiveLeague_setsChatRoomReadOnlyAt() {
        HttpGraphQlTester admin = authenticatedTester("archive-league-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Archived League");
        Long chatRoomId = leagueChatRoomId(leagueId);
        assertThat(readOnlyAt(chatRoomId)).isNull();

        admin.document("""
                        mutation { archiveLeague(leagueId: "%d") { __typename } }
                        """.formatted(leagueId))
                .execute()
                .path("archiveLeague.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveLeagueResponse");

        awaitReadOnly(chatRoomId);
        awaitNoIncompletePublications();
    }

    @Test
    void archiveGroup_setsChatRoomReadOnlyAt() {
        HttpGraphQlTester admin = authenticatedTester("archive-group-admin");
        provisionUser(admin);
        Long groupId = Long.parseLong(admin.document("""
                        mutation {
                          createGroup(input: { name: "Archived Group", timezone: "America/New_York" }) {
                            ... on CreateGroupResponse { group { id } }
                          }
                        }
                        """)
                .execute()
                .path("createGroup.group.id")
                .entity(String.class)
                .get());
        Long chatRoomId = groupChatRoomId(groupId);
        assertThat(readOnlyAt(chatRoomId)).isNull();

        admin.document("""
                        mutation { archiveGroup(groupId: %d) { __typename } }
                        """.formatted(groupId))
                .execute()
                .path("archiveGroup.__typename")
                .entity(String.class)
                .isEqualTo("ArchiveGroupResponse");

        awaitReadOnly(chatRoomId);
        awaitNoIncompletePublications();
    }

    private void inviteAndAccept(HttpGraphQlTester admin, HttpGraphQlTester member, Long leagueId, Long memberId) {
        String invitationId = admin.document("""
                        mutation { sendInvitations(input: {
                          owner: { leagueId: %d },
                          recipients: [{ userId: %d }]
                        }) { ... on SendInvitationsResponse { invitations { id } } } }
                        """.formatted(leagueId, memberId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();
        member.document("""
                        mutation { acceptInvitation(input: { invitationId: %s }) { __typename } }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptInvitationResponse");
    }

    /** Runs a {@code LeagueMemberTargetInput} mutation and asserts its result type. */
    private void expectTypename(
            HttpGraphQlTester tester, String mutation, Long leagueId, Long userId, String expectedTypename) {
        tester.document("""
                        mutation { %s(input: { leagueId: "%d", userId: "%d" }) { __typename } }
                        """.formatted(mutation, leagueId, userId))
                .execute()
                .path(mutation + ".__typename")
                .entity(String.class)
                .isEqualTo(expectedTypename);
    }

    // -------------------------------------------------------------------------
    // Helpers — raw SQL
    // -------------------------------------------------------------------------

    /** Waits until the user's chat role equals {@code expectedRole}; {@code null} means no row. */
    private void awaitChatRole(Long chatRoomId, Long userId, String expectedRole) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(chatRole(chatRoomId, userId)).isEqualTo(expectedRole));
    }

    private void awaitReadOnly(Long chatRoomId) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(readOnlyAt(chatRoomId)).isNotNull());
    }

    private Object readOnlyAt(Long chatRoomId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT read_only_at FROM chat_room WHERE id = ?")) {
                stmt.setLong(1, chatRoomId);
                try (var rs = stmt.executeQuery()) {
                    return rs.next() ? rs.getObject(1) : null;
                }
            }
        });
    }

    private void awaitNoIncompletePublications() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(incompletePublications()).isZero());
    }

    private String chatRole(Long chatRoomId, Long userId) {
        return runInSession(conn -> {
            try (var stmt =
                    conn.prepareStatement("SELECT role FROM chat_room_member WHERE chat_room_id = ? AND user_id = ?")) {
                stmt.setLong(1, chatRoomId);
                stmt.setLong(2, userId);
                try (var rs = stmt.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }
        });
    }

    private long incompletePublications() {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(
                            "SELECT count(*) FROM event_publication WHERE completion_date IS NULL");
                    var rs = stmt.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        });
    }

    private Long leagueChatRoomId(Long leagueId) {
        return selectLong("SELECT chat_room_id FROM league WHERE id = ?", leagueId);
    }

    private Long groupChatRoomId(Long groupId) {
        return selectLong("SELECT chat_room_id FROM casual_group WHERE id = ?", groupId);
    }

    private Long selectLong(String sql, Long id) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(sql)) {
                stmt.setLong(1, id);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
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
