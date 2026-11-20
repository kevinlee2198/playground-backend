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
 * Integration coverage for PR 5's competition-root GraphQL surface: createOrganization →
 * createLeague atomic flow, Cerbos denial on non-admin paths, anonymous PUBLIC league reads
 * (Gap 14), and myLeagues() membership visibility.
 */
class LeagueIntegrationTest extends AbstractIntegrationTest {

    private static final String LEAVE_LEAGUE = """
            mutation {
              leaveLeague(leagueId: "%s") {
                __typename
                ... on LeaveLeagueResponse { membership { id league { id } } }
              }
            }
            """;

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void createLeague_atomically_createsLeagueChatRoomAndCreatorMembership() {
        String adminUserId = "league-admin";
        HttpGraphQlTester admin = authenticatedTester(adminUserId);
        provisionUser(admin);

        // 1. Admin creates an organization (becomes the sole OrganizationAdmin).
        Long organizationId = Long.parseLong(createOrganization(admin, "Test Org"));

        // 2. Admin creates a League — the service atomically inserts the League, its
        //    LeagueChatRoom, and the creator's LeagueMembership(ADMIN) + ChatRoomMember(ADMIN).
        String leagueIdStr = createLeague(admin, organizationId, "Test League");
        Long leagueId = Long.parseLong(leagueIdStr);

        // 3. Verify the league-owned chat room was wired up in the DB (FK league.chat_room_id
        //    → chat_room.id with discriminator LEAGUE + chat_room.league_id = leagueId).
        Long chatRoomId = queryLeagueChatRoomId(leagueId);
        assert chatRoomId != null : "League.chat_room_id must be populated post-create";
        assert "LEAGUE".equals(queryChatRoomType(chatRoomId)) : "ChatRoom must have type=LEAGUE";
        assert leagueId.equals(queryChatRoomLeagueId(chatRoomId)) : "ChatRoom.league_id must back-reference the League";

        // 4. Creator has a ChatRoomMember(ADMIN) row — seeded inline in
        //    ChatRoomService.createLeagueChatRoom (note: notification module doesn't assign
        //    OWNER for league-owned chats).
        String creatorChatRole = queryChatRoomMemberRole(chatRoomId, getCurrentUserId(admin));
        assert "ADMIN".equals(creatorChatRole) : "Creator must be ADMIN in the league chat, got: " + creatorChatRole;

        // 5. myLeagues returns the new league with ADMIN role.
        admin.document("""
                        query { myLeagues(role: ADMIN, first: 10) {
                          edges { node { id name status viewerIsAdmin } }
                        } }
                        """)
                .execute()
                .path("myLeagues.edges[0].node.id")
                .entity(String.class)
                .isEqualTo(leagueIdStr)
                .path("myLeagues.edges[0].node.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(true);
    }

    @Test
    void publicLeague_readableByAnonymous_gap14() {
        String adminUserId = "anon-read-admin";
        HttpGraphQlTester admin = authenticatedTester(adminUserId);
        provisionUser(admin);

        Long organizationId = Long.parseLong(createOrganization(admin, "Public Org"));
        String leagueIdStr = createLeague(admin, organizationId, "Public League");

        // No authentication header — anonymous read should succeed for PUBLIC leagues.
        graphQlTester
                .document("""
                        query { league(idOrSlug: "%s") { id name visibility viewerIsAdmin } }
                        """.formatted(leagueIdStr))
                .execute()
                .path("league.id")
                .entity(String.class)
                .isEqualTo(leagueIdStr)
                .path("league.visibility")
                .entity(String.class)
                .isEqualTo("PUBLIC")
                .path("league.viewerIsAdmin")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    @Test
    void anonymousOnPublicLeague_getsLeagueWithNullChatRoomAndNoErrors() {
        LeagueMember seeded = leagueMemberOf("PUBLIC", "anon-chat");

        graphQlTester
                .document("""
                        query { league(idOrSlug: "%s") { id chatRoom { id } } }
                        """.formatted(seeded.leagueId()))
                .execute()
                .errors()
                .verify()
                .path("league.id")
                .entity(String.class)
                .isEqualTo(seeded.leagueId())
                .path("league.chatRoom")
                .valueIsNull();
    }

    @Test
    void member_getsChatRoom() {
        LeagueMember seeded = leagueMemberOf("PUBLIC", "member-chat");
        Long chatRoomId = queryLeagueChatRoomId(Long.parseLong(seeded.leagueId()));
        Long memberId = getCurrentUserId(seeded.member());
        // league.chatRoom resolves only for chat-room members, and LeagueChatRoomSyncListener
        // adds the member's chat row asynchronously after the accept commits.
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(queryChatRoomMemberRole(chatRoomId, memberId))
                        .isEqualTo("MEMBER"));

        seeded.member()
                .document("""
                        query { league(idOrSlug: "%s") { id chatRoom { id } } }
                        """.formatted(seeded.leagueId()))
                .execute()
                .errors()
                .verify()
                .path("league.chatRoom.id")
                .entity(String.class)
                .isEqualTo(String.valueOf(chatRoomId));
    }

    @Test
    void nonMemberOrgAdmin_getsNullChatRoom() {
        HttpGraphQlTester admin = authenticatedTester("orgadmin-chat-owner");
        provisionUser(admin);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String orgId = fixtures.createOrganization("Chat Org");
        String leagueId = fixtures.createLeague(orgId, "Chat League", "PUBLIC");
        HttpGraphQlTester orgAdmin = authenticatedTester("orgadmin-chat-other");
        provisionUser(orgAdmin);
        fixtures.addOrgAdmin(orgId, getCurrentUserId(orgAdmin));

        orgAdmin.document("""
                        query { league(idOrSlug: "%s") { id chatRoom { id } } }
                        """.formatted(leagueId))
                .execute()
                .errors()
                .verify()
                .path("league.id")
                .entity(String.class)
                .isEqualTo(leagueId)
                .path("league.chatRoom")
                .valueIsNull();
    }

    @Test
    void unlistedLeague_hiddenFromAnonymous_gap14() {
        String adminUserId = "unlisted-admin";
        HttpGraphQlTester admin = authenticatedTester(adminUserId);
        provisionUser(admin);

        Long organizationId = Long.parseLong(createOrganization(admin, "Hidden Org"));
        // Create league as UNLISTED.
        String leagueIdStr = admin.document("""
                        mutation {
                          createLeague(input: {
                            organizationId: %d,
                            name: "Unlisted League",
                            sportType: BASKETBALL,
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } },
                            visibility: UNLISTED,
                            timezone: "America/New_York"
                          }) {
                            ... on CreateLeagueResponse { league { id } }
                          }
                        }
                        """.formatted(organizationId))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();

        // Anonymous read of UNLISTED league returns null — service-layer visibility filter.
        graphQlTester
                .document("""
                        query { league(idOrSlug: "%s") { id } }
                        """.formatted(leagueIdStr))
                .execute()
                .path("league")
                .valueIsNull();
    }

    @Test
    void nonAdmin_cannotCreateLeague_cerbosDenial() {
        // Admin owns the org, but Bob is a stranger attempting to create a League under it.
        HttpGraphQlTester admin = authenticatedTester("denial-admin");
        provisionUser(admin);
        Long organizationId = Long.parseLong(createOrganization(admin, "Admin Org"));

        HttpGraphQlTester bob = authenticatedTester("bob-stranger");
        provisionUser(bob);

        // Controller catches AccessDeniedException and maps to InsufficientOrganizationRoleError
        // inside the CreateLeagueResult union.
        bob.document("""
                        mutation {
                          createLeague(input: {
                            organizationId: %d,
                            name: "Unauthorized League",
                            sportType: BASKETBALL,
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } },
                            timezone: "UTC"
                          }) {
                            __typename
                          }
                        }
                        """.formatted(organizationId))
                .execute()
                .path("createLeague.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientOrganizationRoleError");
    }

    /**
     * The leave and the back-ref read happen in ONE request, so the leave's Cerbos check has already
     * memoised the pre-leave league roles on the principal — this fails unless leaveLeague clears it.
     */
    @Test
    void leaveUnlistedLeague_sameRequest_membershipLeagueIsNull() {
        LeagueMember seeded = leagueMemberOf("UNLISTED", "leave-unlisted");

        seeded.member()
                .document(LEAVE_LEAGUE.formatted(seeded.leagueId()))
                .execute()
                .path("leaveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeaveLeagueResponse")
                .path("leaveLeague.membership.id")
                .hasValue()
                .path("leaveLeague.membership.league")
                .valueIsNull();
    }

    @Test
    void leavePublicLeague_sameRequest_membershipLeagueStillResolves() {
        LeagueMember seeded = leagueMemberOf("PUBLIC", "leave-public");

        seeded.member()
                .document(LEAVE_LEAGUE.formatted(seeded.leagueId()))
                .execute()
                .path("leaveLeague.__typename")
                .entity(String.class)
                .isEqualTo("LeaveLeagueResponse")
                .path("leaveLeague.membership.league.id")
                .entity(String.class)
                .isEqualTo(seeded.leagueId());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private record LeagueMember(String leagueId, HttpGraphQlTester member) {}

    /** Seeds an org + league with {@code visibility} plus a non-admin MEMBER of it. */
    private LeagueMember leagueMemberOf(String visibility, String subPrefix) {
        HttpGraphQlTester admin = authenticatedTester(subPrefix + "-admin");
        provisionUser(admin);
        LeagueTestFixtures fixtures = new LeagueTestFixtures(admin);
        String orgId = fixtures.createOrganization(subPrefix + " Org");
        String leagueId = fixtures.createLeague(orgId, subPrefix + " League", visibility);
        HttpGraphQlTester member = authenticatedTester(subPrefix + "-member");
        provisionUser(member);
        fixtures.addMember(leagueId, member, getCurrentUserId(member));
        return new LeagueMember(leagueId, member);
    }

    private String createOrganization(HttpGraphQlTester tester, String name) {
        return tester.document("""
                        mutation {
                          createOrganization(input: { name: "%s" }) {
                            ... on CreateOrganizationResponse { organization { id } }
                          }
                        }
                        """.formatted(name))
                .execute()
                .path("createOrganization.organization.id")
                .entity(String.class)
                .get();
    }

    private String createLeague(HttpGraphQlTester tester, Long organizationId, String name) {
        return tester.document("""
                        mutation {
                          createLeague(input: {
                            organizationId: %d,
                            name: "%s",
                            sportType: BASKETBALL,
                            gameDefaults: { basketball: { format: FIVE_ON_FIVE, periods: 4 } },
                            visibility: PUBLIC,
                            timezone: "America/New_York"
                          }) {
                            __typename
                            ... on CreateLeagueResponse { league { id name status visibility timezone } }
                          }
                        }
                        """.formatted(organizationId, name))
                .execute()
                .path("createLeague.league.id")
                .entity(String.class)
                .get();
    }

    private Long queryLeagueChatRoomId(Long leagueId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT chat_room_id FROM league WHERE id = ?")) {
                stmt.setLong(1, leagueId);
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

    private Long queryChatRoomLeagueId(Long chatRoomId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT league_id FROM chat_room WHERE id = ?")) {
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
