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

        LeagueTestFixtures leagues = new LeagueTestFixtures(admin);
        String league = leagueId.toString();
        leagues.addMember(league, member, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        leagues.changeRole(league, memberId, "ADMIN");
        awaitChatRole(chatRoomId, memberId, "ADMIN");

        leagues.changeRole(league, memberId, "MEMBER");
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        leagues.removeMember(league, memberId);
        awaitChatRole(chatRoomId, memberId, null);

        awaitNoIncompletePublications();
    }

    @Test
    void leavingALeague_removesChatRoomMember() {
        HttpGraphQlTester admin = authenticatedTester("leave-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Leave League");
        Long chatRoomId = leagueChatRoomId(leagueId);

        HttpGraphQlTester member = authenticatedTester("leave-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);
        new LeagueTestFixtures(admin).addMember(leagueId.toString(), member, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        MemberTestFixtures.does(member, MemberTestFixtures.leave("leagueId", leagueId.toString()));
        awaitChatRole(chatRoomId, memberId, null);

        awaitNoIncompletePublications();
    }

    @Test
    void leagueMember_leavingLeagueChatRoomManually_isRefused() {
        HttpGraphQlTester admin = authenticatedTester("managed-admin");
        provisionUser(admin);
        Long leagueId = createLeague(admin, "Managed League");
        Long chatRoomId = leagueChatRoomId(leagueId);

        HttpGraphQlTester member = authenticatedTester("managed-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);
        new LeagueTestFixtures(admin).addMember(leagueId.toString(), member, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        member.document("""
                        mutation { leaveChatRoom(input: { chatRoomId: %d }) { __typename } }
                        """.formatted(chatRoomId))
                .execute()
                .path("leaveChatRoom.__typename")
                .entity(String.class)
                .isEqualTo("RefusedError");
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
        new LeagueTestFixtures(admin).addMember(leagueId.toString(), member, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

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
        GroupTestFixtures groups = new GroupTestFixtures(admin);
        String groupId = groups.createGroup("Sync Group");
        Long chatRoomId = groupChatRoomId(Long.valueOf(groupId));

        HttpGraphQlTester member = authenticatedTester("group-sync-member");
        provisionUser(member);
        Long memberId = getCurrentUserId(member);

        groups.addMember(groupId, member, memberId);
        awaitChatRole(chatRoomId, memberId, "MEMBER");

        groups.removeMember(groupId, memberId);
        awaitChatRole(chatRoomId, memberId, null);

        awaitNoIncompletePublications();
    }

    private Long createLeague(HttpGraphQlTester admin, String name) {
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        return Long.parseLong(fixtures.createLeague(fixtures.createOrganization(name + " Org"), name, "PUBLIC"));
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
        Long groupId = Long.parseLong(new GroupTestFixtures(admin).createGroup("Archived Group"));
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
        return selectLong("SELECT id FROM chat_room WHERE community_id = ?", leagueId);
    }

    private Long groupChatRoomId(Long groupId) {
        return selectLong("SELECT id FROM chat_room WHERE community_id = ?", groupId);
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
