package com.wilton.playground.integration;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

/**
 * Integration tests for the shared invitation flow (PR 4): send → accept via direct-add and
 * token-gate paths, Cerbos denial enforcement, token-mismatch, duplicate dedupe, expiry.
 *
 * <p>PR 4 does not yet ship the organization / league / group creation mutations (those land in
 * PR 5 / PR 8), so the owning-aggregate fixtures are inserted via raw SQL against the Testcontainer
 * DB. Everything else (user provisioning, invitation send / accept / decline) flows through
 * GraphQL. The no-op {@code LeagueMembershipFacade} / {@code LeaguePlayerFacade} /
 * {@code GroupMembershipFacade} beans from {@code LeagueFacadeDefaultConfiguration} stay in
 * place — accepted invitations therefore transition the {@code Invitation} row but do NOT create
 * membership rows in this PR (assertions reflect that).
 */
class InvitationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private EntityManagerFactory emf;

    private Long organizationId;
    private Long leagueId;
    private String adminUserId;
    private Long adminUserInternalId;

    @BeforeEach
    void setUpFixtures() {
        // Provision the admin user via GraphQL so the JWT converter mints the row.
        adminUserId = "invite-admin";
        HttpGraphQlTester admin = authenticatedTester(adminUserId);
        provisionUser(admin);
        adminUserInternalId = getCurrentUserId(admin);

        // Insert organization + league directly — the league-creation mutations land in PR 5.
        organizationId = insertOrganization(adminUserInternalId, "org-under-test");
        insertOrganizationAdmin(organizationId, adminUserInternalId);
        leagueId = insertLeague(organizationId, adminUserInternalId, "league-under-test");
    }

    // =========================================================================
    // Scenario 1: happy path — email invitation accepted via token bypass
    // =========================================================================

    @Test
    void sendByEmail_acceptedByToken_transitionsToAccepted() {
        HttpGraphQlTester admin = authenticatedTester(adminUserId);

        String token = sendInvitationByEmailAndReturnToken(admin, leagueId, "stranger@example.com");

        // Stranger registers (provisions PlaygroundUser via JWT converter) and accepts via token.
        HttpGraphQlTester stranger = authenticatedTester("stranger-user");
        provisionUser(stranger);

        stranger.document("""
                        mutation {
                          acceptInvitation(input: { token: "%s" }) {
                            __typename
                            ... on AcceptInvitationResponse {
                              invitation { id status }
                            }
                          }
                        }
                        """.formatted(token))
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptInvitationResponse")
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
        // NOTE: PR 4 ships no-op LeagueMembership/LeaguePlayer facades — membership rows are NOT
        // created here. PR 5 wires the real facade and the acceptance will then produce rows.
    }

    // =========================================================================
    // Scenario 2: direct-add by userId, accepted via invitationId
    // =========================================================================

    @Test
    void sendByUserId_acceptedByInvitationId_transitionsToAccepted() {
        HttpGraphQlTester admin = authenticatedTester(adminUserId);

        // Invitee must exist before the direct-add send so we can pass their internal Long id.
        HttpGraphQlTester invitee = authenticatedTester("direct-add-invitee");
        provisionUser(invitee);
        Long inviteeInternalId = getCurrentUserId(invitee);

        String invitationId = admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [{ userId: %d }]
                          }) {
                            ... on SendInvitationsResponse {
                              invitations { id }
                            }
                          }
                        }
                        """.formatted(leagueId, inviteeInternalId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();

        invitee.document("""
                        mutation {
                          acceptInvitation(input: { invitationId: %s }) {
                            __typename
                            ... on AcceptInvitationResponse {
                              invitation { status }
                            }
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    // =========================================================================
    // Scenario 3: Cerbos denial — non-admin attempts to send
    // =========================================================================

    @Test
    void nonAdminSend_isDeniedByCerbos() {
        HttpGraphQlTester stranger = authenticatedTester("unauth-sender");
        provisionUser(stranger);

        stranger.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [{ email: "x@example.com" }]
                          }) {
                            __typename
                          }
                        }
                        """.formatted(leagueId))
                .execute()
                .errors()
                .expect(error -> "FORBIDDEN".equals(error.getExtensions().get("classification")));
    }

    // =========================================================================
    // Scenario 4: token mismatch / unknown token → InvitationNotFoundError
    // =========================================================================

    @Test
    void acceptWithUnknownToken_returnsInvitationNotFoundError() {
        HttpGraphQlTester stranger = authenticatedTester("wrong-token-user");
        provisionUser(stranger);

        stranger.document("""
                        mutation {
                          acceptInvitation(input: { token: "not-a-real-token-xyz" }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationNotFoundError");
    }

    // =========================================================================
    // Scenario 5: duplicate send collapses within batch
    // =========================================================================

    @Test
    void duplicateRecipientsWithinBatch_areCollapsed() {
        HttpGraphQlTester admin = authenticatedTester(adminUserId);

        admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [
                              { email: "dup@example.com" },
                              { email: "DUP@example.com" }
                            ]
                          }) {
                            ... on SendInvitationsResponse {
                              invitations { id }
                              skippedDuplicates
                            }
                          }
                        }
                        """.formatted(leagueId))
                .execute()
                .path("sendInvitations.invitations")
                .entityList(Object.class)
                .hasSize(1)
                .path("sendInvitations.skippedDuplicates")
                .entityList(String.class)
                .hasSize(1);
    }

    // =========================================================================
    // Scenario 6: expired invitation → InvitationExpiredError
    // =========================================================================

    @Test
    void acceptExpiredInvitation_returnsInvitationExpiredError() {
        HttpGraphQlTester admin = authenticatedTester(adminUserId);

        // Send a fresh invitation, then back-date its expiry via raw SQL so the next accept fails
        // with the expired branch rather than not-found.
        HttpGraphQlTester invitee = authenticatedTester("expired-invitee");
        provisionUser(invitee);
        Long inviteeInternalId = getCurrentUserId(invitee);

        String invitationId = admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [{ userId: %d }]
                          }) {
                            ... on SendInvitationsResponse {
                              invitations { id }
                            }
                          }
                        }
                        """.formatted(leagueId, inviteeInternalId))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();

        backdateInvitationExpiry(Long.parseLong(invitationId), Instant.now().minus(1, ChronoUnit.DAYS));

        invitee.document("""
                        mutation {
                          acceptInvitation(input: { invitationId: %s }) {
                            __typename
                          }
                        }
                        """.formatted(invitationId))
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationExpiredError");
    }

    // -------------------------------------------------------------------------
    // Helpers — GraphQL
    // -------------------------------------------------------------------------

    private String sendInvitationByEmailAndReturnToken(HttpGraphQlTester admin, Long leagueId, String email) {
        String invitationId = admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [{ email: "%s" }]
                          }) {
                            ... on SendInvitationsResponse {
                              invitations { id }
                            }
                          }
                        }
                        """.formatted(leagueId, email))
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .get();

        return loadInvitationToken(Long.parseLong(invitationId));
    }

    // -------------------------------------------------------------------------
    // Helpers — raw SQL setup
    // -------------------------------------------------------------------------

    private Long insertOrganization(Long creatorUserId, String slug) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement(
                    "INSERT INTO organization (slug, name, created_by_id) VALUES (?, ?, ?) RETURNING id")) {
                stmt.setString(1, slug);
                stmt.setString(2, slug);
                stmt.setLong(3, creatorUserId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    private void insertOrganizationAdmin(Long orgId, Long userId) {
        runInSession(conn -> {
            try (var stmt =
                    conn.prepareStatement("INSERT INTO organization_admin (organization_id, user_id, accepted_at)"
                            + " VALUES (?, ?, NOW())")) {
                stmt.setLong(1, orgId);
                stmt.setLong(2, userId);
                stmt.executeUpdate();
                return null;
            }
        });
    }

    private Long insertLeague(Long orgId, Long creatorUserId, String slug) {
        // league has NOT NULL chat_room_id FK; insert a scratch chat_room first.
        Long chatRoomId = runInSession(conn -> {
            try (var stmt =
                    conn.prepareStatement("INSERT INTO chat_room (name, room_type) VALUES (?, 'GROUP') RETURNING id")) {
                stmt.setString(1, slug + "-chat");
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
        return runInSession(conn -> {
            try (var stmt =
                    conn.prepareStatement("INSERT INTO league (organization_id, slug, name, sport_type, timezone,"
                            + " chat_room_id, created_by_id) VALUES (?, ?, ?, 'BASKETBALL', 'UTC', ?, ?)"
                            + " RETURNING id")) {
                stmt.setLong(1, orgId);
                stmt.setString(2, slug);
                stmt.setString(3, slug);
                stmt.setLong(4, chatRoomId);
                stmt.setLong(5, creatorUserId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    private String loadInvitationToken(Long invitationId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT token FROM invitation WHERE id = ?")) {
                stmt.setLong(1, invitationId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getString(1);
                }
            }
        });
    }

    private void backdateInvitationExpiry(Long invitationId, Instant expiresAt) {
        runInSession(conn -> {
            try (var stmt = conn.prepareStatement("UPDATE invitation SET expires_at = ? WHERE id = ?")) {
                stmt.setObject(1, expiresAt.atOffset(ZoneOffset.UTC));
                stmt.setLong(2, invitationId);
                stmt.executeUpdate();
                return null;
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
