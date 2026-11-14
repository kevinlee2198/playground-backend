package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.hibernate.SessionFactory;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.graphql.test.tester.WebSocketGraphQlTester;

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
    // Scenario 1: happy path — email invitation accepted by token with a verified matching email
    // =========================================================================

    @Test
    void emailInvitation_acceptedByToken_transitionsToAccepted() {
        // sendInvitations rejects email recipients (I5), so the row is inserted directly.
        String token = "email-accept-token";
        insertInvitation(null, "stranger@example.com", token);

        // Stranger registers (provisions PlaygroundUser via JWT converter) with the invited email,
        // verified, and accepts via token.
        HttpGraphQlTester stranger =
                authenticatedTester("stranger-user", "stranger-user", "stranger@example.com", true);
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
    // Scenario 3: Cerbos denial — non-admin attempts to send to a league they can read
    // =========================================================================

    @Test
    void nonAdminSend_onPublicLeague_returnsInsufficientLeagueRole() {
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
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError");
    }

    @Test
    void sendInvitations_emailOnly_returnsEmailInvitationsUnavailableError_andNoRow() {
        HttpGraphQlTester admin = authenticatedTester(adminUserId);
        long before = countInvitations();

        admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [{ email: "x@example.com" }]
                          }) {
                            __typename
                            ... on EmailInvitationsUnavailableError { message }
                          }
                        }
                        """.formatted(leagueId))
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("EmailInvitationsUnavailableError")
                .path("sendInvitations.message")
                .entity(String.class)
                .isEqualTo(
                        "Email invitations are not available yet. Invite existing users by id or share an invite link.");

        assertThat(countInvitations()).isEqualTo(before);
    }

    /** The prior SENT row is revoked before the new one is inserted, so the pending unique index never sees two. */
    @Test
    void sendInvitations_toUserWithPendingInvitation_replacesIt() {
        HttpGraphQlTester admin = authenticatedTester(adminUserId);
        HttpGraphQlTester invitee = authenticatedTester("re-invite-invitee");
        provisionUser(invitee);
        Long inviteeId = getCurrentUserId(invitee);
        String send = """
                mutation {
                  sendInvitations(input: { owner: { leagueId: %d }, recipients: [{ userId: %d }] }) {
                    __typename
                    ... on SendInvitationsResponse { invitations { id } }
                  }
                }
                """.formatted(leagueId, inviteeId);
        Long prior = admin.document(send)
                .execute()
                .path("sendInvitations.invitations[0].id")
                .entity(Long.class)
                .get();

        Long replacement = admin.document(send)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("SendInvitationsResponse")
                .path("sendInvitations.invitations[0].id")
                .entity(Long.class)
                .get();

        assertThat(replacement).isNotEqualTo(prior);
        assertThat(invitationStatus(prior)).isEqualTo("REVOKED");
        assertThat(invitationStatus(replacement)).isEqualTo("SENT");
        assertThat(sentInvitationCount(inviteeId)).isOne();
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
        HttpGraphQlTester invitee = authenticatedTester("dup-invitee");
        provisionUser(invitee);
        Long inviteeInternalId = getCurrentUserId(invitee);

        admin.document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: %d },
                            recipients: [
                              { userId: %d },
                              { userId: %d }
                            ]
                          }) {
                            ... on SendInvitationsResponse {
                              invitations { id }
                              skippedDuplicates
                            }
                          }
                        }
                        """.formatted(leagueId, inviteeInternalId, inviteeInternalId))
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

    // =========================================================================
    // Recipient binding (N9): a token accept needs the invitee, or a verified
    // email matching the invitation's email. Rows are inserted directly so the
    // fixtures do not depend on sendInvitations accepting email-only recipients.
    // =========================================================================

    @Nested
    class RecipientBinding {

        private static final String ACCEPT_BY_TOKEN = """
                mutation {
                  acceptInvitation(input: { token: "%s" }) {
                    __typename
                    ... on AcceptInvitationResponse {
                      invitation { status }
                    }
                    ... on InvitationRecipientMismatchError {
                      message
                    }
                  }
                }
                """;

        @Test
        void otherSignedInUserHoldingToken_getsRecipientMismatch() {
            insertInvitation(null, "invitee@example.com", "rb-token-other");
            // Verified, so the denial can only come from the email mismatch.
            HttpGraphQlTester other = authenticatedTester("rb-other", "rb-other", "other@example.com", true);
            provisionUser(other);

            other.document(ACCEPT_BY_TOKEN.formatted("rb-token-other"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationRecipientMismatchError")
                    .path("acceptInvitation.message")
                    .entity(String.class)
                    .isEqualTo("This invitation was sent to a different account.");
        }

        @Test
        void verifiedMatchingEmail_accepts() {
            insertInvitation(null, "invitee@example.com", "rb-token-verified");
            HttpGraphQlTester invitee = authenticatedTester("rb-verified", "rb-verified", "invitee@example.com", true);
            provisionUser(invitee);

            invitee.document(ACCEPT_BY_TOKEN.formatted("rb-token-verified"))
                    .execute()
                    .path("acceptInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }

        @Test
        void acceptByToken_verifiedEmailDifferingOnlyByCase_succeeds() {
            insertInvitation(null, "Stranger@Example.com", "rb-token-case");
            HttpGraphQlTester invitee = authenticatedTester("rb-case", "rb-case", "stranger@example.com", true);
            provisionUser(invitee);

            invitee.document(ACCEPT_BY_TOKEN.formatted("rb-token-case"))
                    .execute()
                    .path("acceptInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }

        @Test
        void unverifiedMatchingEmail_getsRecipientMismatch() {
            insertInvitation(null, "invitee@example.com", "rb-token-unverified");
            HttpGraphQlTester invitee =
                    authenticatedTester("rb-unverified", "rb-unverified", "invitee@example.com", false);
            provisionUser(invitee);

            invitee.document(ACCEPT_BY_TOKEN.formatted("rb-token-unverified"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationRecipientMismatchError");
        }

        @Test
        void storedEmailDiffersFromVerifiedJwtEmail_getsRecipientMismatch() {
            insertInvitation(null, "victim@example.com", "rb-token-stored");
            // Provisioned with the default (unverified) email, then re-authenticated with the
            // victim's email marked verified: the stored email still differs, so no EMAIL_VERIFIED.
            provisionUser(authenticatedTester("rb-stored", "rb-stored"));
            HttpGraphQlTester attacker = authenticatedTester("rb-stored", "rb-stored", "victim@example.com", true);

            attacker.document(ACCEPT_BY_TOKEN.formatted("rb-token-stored"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationRecipientMismatchError");
        }

        @Test
        void webSocketAccept_verifiedMatchingEmail_accepts() {
            insertInvitation(null, "ws-invitee@example.com", "rb-token-ws");
            WebSocketGraphQlTester invitee = authenticatedWsTester("rb-ws", "rb-ws", "ws-invitee@example.com", true);

            invitee.document(ACCEPT_BY_TOKEN.formatted("rb-token-ws"))
                    .execute()
                    .path("acceptInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }

        @Test
        void inviteeByUserId_tokenPath_accepts() {
            HttpGraphQlTester invitee = authenticatedTester("rb-by-id");
            provisionUser(invitee);
            insertInvitation(getCurrentUserId(invitee), null, "rb-token-by-id");

            invitee.document(ACCEPT_BY_TOKEN.formatted("rb-token-by-id"))
                    .execute()
                    .path("acceptInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }
    }

    // =========================================================================
    // Rule 0 (authorize before reveal): the read check runs first, then the
    // action check, then the lifecycle check — so a caller learns an
    // invitation's state, or a league's id, only once they are entitled to.
    // =========================================================================

    @Nested
    class RuleZero {

        private static final String SEND = """
                mutation {
                  sendInvitations(input: { owner: { leagueId: %d }, recipients: [{ email: "r0@example.com" }] }) {
                    __typename
                  }
                }
                """;

        private static final String REVOKE = """
                mutation {
                  revokeInvitation(invitationId: %d) {
                    __typename
                    ... on InvitationAlreadyRespondedError { currentStatus }
                  }
                }
                """;

        private static final String RESEND = """
                mutation {
                  resendInvitation(invitationId: %d) { __typename }
                }
                """;

        private static final String DECLINE = """
                mutation {
                  declineInvitation(invitationId: %d) {
                    __typename
                    ... on DeclineInvitationResponse { invitation { status } }
                  }
                }
                """;

        private static final String ACCEPT_BY_TOKEN = """
                mutation {
                  acceptInvitation(input: { token: "%s" }) {
                    __typename
                    ... on InvitationAlreadyRespondedError { currentStatus }
                  }
                }
                """;

        private Long unlistedLeagueId;

        @BeforeEach
        void insertUnlistedLeague() {
            unlistedLeagueId = insertLeague(organizationId, adminUserInternalId, "unlisted-league", "UNLISTED");
        }

        @Test
        void revokeAccepted_byAdmin_returnsAlreadyResponded() {
            Long inviteeId = provisionAndGetId("r0-accepted-invitee");
            Long invitationId = insertInvitation(leagueId, inviteeId, null, "r0-tok-accepted", "ACCEPTED", inAWeek());

            authenticatedTester(adminUserId)
                    .document(REVOKE.formatted(invitationId))
                    .execute()
                    .path("revokeInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationAlreadyRespondedError")
                    .path("revokeInvitation.currentStatus")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }

        @Test
        void revoke_byInviteeOfUnlistedLeague_returnsInvitationNotFound() {
            Long inviteeId = provisionAndGetId("r0-unl-invitee");
            Long invitationId = insertInvitation(unlistedLeagueId, inviteeId, null, "r0-tok-unl", "SENT", inAWeek());

            authenticatedTester("r0-unl-invitee")
                    .document(REVOKE.formatted(invitationId))
                    .execute()
                    .path("revokeInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationNotFoundError");
        }

        @Test
        void resend_byInviteeOfUnlistedLeague_returnsInvitationNotFound() {
            Long inviteeId = provisionAndGetId("r0-unl-resend-invitee");
            Long invitationId =
                    insertInvitation(unlistedLeagueId, inviteeId, null, "r0-tok-unl-resend", "SENT", inAWeek());

            authenticatedTester("r0-unl-resend-invitee")
                    .document(RESEND.formatted(invitationId))
                    .execute()
                    .path("resendInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationNotFoundError");
        }

        @Test
        void revoke_byMemberOfPublicLeague_returnsInsufficientLeagueRole() {
            Long memberId = provisionAndGetId("r0-member-invitee");
            insertLeagueMembership(leagueId, memberId, "MEMBER", "2026-01-01T00:00:00Z");
            Long invitationId = insertInvitation(leagueId, memberId, null, "r0-tok-member", "SENT", inAWeek());

            authenticatedTester("r0-member-invitee")
                    .document("""
                            mutation {
                              revokeInvitation(invitationId: %d) {
                                __typename
                                ... on InsufficientLeagueRoleError { leagueId }
                              }
                            }
                            """.formatted(invitationId))
                    .execute()
                    .path("revokeInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InsufficientLeagueRoleError")
                    .path("revokeInvitation.leagueId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(leagueId));
        }

        @Test
        void revoke_byStranger_returnsInvitationNotFound() {
            Long inviteeId = provisionAndGetId("r0-revoke-invitee");
            Long invitationId = insertInvitation(leagueId, inviteeId, null, "r0-tok-stranger", "SENT", inAWeek());
            provisionAndGetId("r0-revoke-stranger");

            authenticatedTester("r0-revoke-stranger")
                    .document(REVOKE.formatted(invitationId))
                    .execute()
                    .path("revokeInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationNotFoundError");
        }

        @Test
        void resend_byStrangerOnUnlistedLeague_returnsInvitationNotFound() {
            Long inviteeId = provisionAndGetId("r0-resend-invitee");
            Long invitationId =
                    insertInvitation(unlistedLeagueId, inviteeId, null, "r0-tok-resend-stranger", "SENT", inAWeek());
            provisionAndGetId("r0-resend-stranger");

            authenticatedTester("r0-resend-stranger")
                    .document(RESEND.formatted(invitationId))
                    .execute()
                    .path("resendInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationNotFoundError");
        }

        @Test
        void send_byMember_returnsInsufficientLeagueRole() {
            Long memberId = provisionAndGetId("r0-send-member");
            insertLeagueMembership(leagueId, memberId, "MEMBER", "2026-01-01T00:00:00Z");

            authenticatedTester("r0-send-member")
                    .document("""
                            mutation {
                              sendInvitations(input: {
                                owner: { leagueId: %d },
                                recipients: [{ email: "r0@example.com" }]
                              }) {
                                __typename
                                ... on InsufficientLeagueRoleError { leagueId }
                              }
                            }
                            """.formatted(leagueId))
                    .execute()
                    .path("sendInvitations.__typename")
                    .entity(String.class)
                    .isEqualTo("InsufficientLeagueRoleError")
                    .path("sendInvitations.leagueId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(leagueId));
        }

        @Test
        void send_byStrangerOnUnlistedLeague_returnsOwnerNotFound() {
            provisionAndGetId("r0-send-stranger");

            authenticatedTester("r0-send-stranger")
                    .document(SEND.formatted(unlistedLeagueId))
                    .execute()
                    .path("sendInvitations.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationOwnerNotFoundError");
        }

        @Test
        void decline_byAdminNotInvitee_returnsRecipientMismatch() {
            Long inviteeId = provisionAndGetId("r0-decline-invitee");
            Long invitationId = insertInvitation(leagueId, inviteeId, null, "r0-tok-decline-admin", "SENT", inAWeek());

            authenticatedTester(adminUserId)
                    .document(DECLINE.formatted(invitationId))
                    .execute()
                    .path("declineInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationRecipientMismatchError");
        }

        @Test
        void decline_byInvitee_declines() {
            Long inviteeId = provisionAndGetId("r0-decliner");
            Long invitationId = insertInvitation(leagueId, inviteeId, null, "r0-tok-decliner", "SENT", inAWeek());

            authenticatedTester("r0-decliner")
                    .document(DECLINE.formatted(invitationId))
                    .execute()
                    .path("declineInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("DeclineInvitationResponse")
                    .path("declineInvitation.invitation.status")
                    .entity(String.class)
                    .isEqualTo("DECLINED");
        }

        @Test
        void acceptByToken_expiredInvitation_returnsExpiredErrorForRecipient() {
            Long inviteeId = provisionAndGetId("r0-expired-invitee");
            insertInvitation(leagueId, inviteeId, null, "r0-tok-expired", "SENT", aDayAgo());

            authenticatedTester("r0-expired-invitee")
                    .document(ACCEPT_BY_TOKEN.formatted("r0-tok-expired"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationExpiredError");
        }

        @Test
        void acceptByToken_expiredInvitation_foreignUser_returnsRecipientMismatch() {
            Long inviteeId = provisionAndGetId("r0-expired-owner");
            insertInvitation(leagueId, inviteeId, null, "r0-tok-expired-foreign", "SENT", aDayAgo());
            provisionAndGetId("r0-expired-foreign");

            authenticatedTester("r0-expired-foreign")
                    .document(ACCEPT_BY_TOKEN.formatted("r0-tok-expired-foreign"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationRecipientMismatchError");
        }

        @Test
        void acceptByToken_alreadyAccepted_returnsAlreadyRespondedForRecipient() {
            Long inviteeId = provisionAndGetId("r0-used-invitee");
            insertInvitation(leagueId, inviteeId, null, "r0-tok-used", "ACCEPTED", inAWeek());

            authenticatedTester("r0-used-invitee")
                    .document(ACCEPT_BY_TOKEN.formatted("r0-tok-used"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationAlreadyRespondedError")
                    .path("acceptInvitation.currentStatus")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");
        }

        @Test
        void acceptByToken_usedToken_foreignUser_returnsRecipientMismatch() {
            Long inviteeId = provisionAndGetId("r0-used-owner");
            insertInvitation(leagueId, inviteeId, null, "r0-tok-used-foreign", "ACCEPTED", inAWeek());
            provisionAndGetId("r0-used-foreign");

            authenticatedTester("r0-used-foreign")
                    .document(ACCEPT_BY_TOKEN.formatted("r0-tok-used-foreign"))
                    .execute()
                    .path("acceptInvitation.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationRecipientMismatchError");
        }

        private Long provisionAndGetId(String keycloakSub) {
            HttpGraphQlTester tester = authenticatedTester(keycloakSub);
            provisionUser(tester);
            return getCurrentUserId(tester);
        }

        private Instant inAWeek() {
            return Instant.now().plus(7, ChronoUnit.DAYS);
        }

        private Instant aDayAgo() {
            return Instant.now().minus(1, ChronoUnit.DAYS);
        }
    }

    // =========================================================================
    // Invite links: authorize before reveal, typed role and validation errors
    // =========================================================================

    @Nested
    class InviteLinkAuthorization {

        private static final String CREATE_LEAGUE_LINK = """
                mutation {
                  createInviteLink(input: { owner: { leagueId: %d }%s }) {
                    __typename
                    ... on CreateInviteLinkResponse { token }
                    ... on InsufficientLeagueRoleError { leagueId }
                    ... on InvalidInputError { field code }
                  }
                }
                """;

        private static final String REVOKE_LINK = """
                mutation {
                  revokeInviteLink(linkId: %d) {
                    __typename
                    ... on RevokeInviteLinkResponse { inviteLink { id } }
                  }
                }
                """;

        private Long unlistedLeagueId;

        @BeforeEach
        void insertUnlistedLeague() {
            unlistedLeagueId = insertLeague(organizationId, adminUserInternalId, "unlisted-link-league", "UNLISTED");
        }

        @Test
        void createInviteLink_byAdmin_returnsToken() {
            authenticatedTester(adminUserId)
                    .document(CREATE_LEAGUE_LINK.formatted(leagueId, ", maxUses: 3"))
                    .execute()
                    .path("createInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("CreateInviteLinkResponse")
                    .path("createInviteLink.token")
                    .entity(String.class)
                    .matches(token -> !token.isBlank());
        }

        @Test
        void createInviteLink_nonPositiveMaxUses_returnsInvalidInput() {
            authenticatedTester(adminUserId)
                    .document(CREATE_LEAGUE_LINK.formatted(leagueId, ", maxUses: 0"))
                    .execute()
                    .path("createInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidInputError")
                    .path("createInviteLink.field")
                    .entity(String.class)
                    .isEqualTo("maxUses")
                    .path("createInviteLink.code")
                    .entity(String.class)
                    .isEqualTo("MUST_BE_POSITIVE");
        }

        @Test
        void createInviteLink_pastExpiry_returnsInvalidInput() {
            authenticatedTester(adminUserId)
                    .document(CREATE_LEAGUE_LINK.formatted(leagueId, ", expiresAt: \"2020-01-01T00:00:00Z\""))
                    .execute()
                    .path("createInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidInputError")
                    .path("createInviteLink.code")
                    .entity(String.class)
                    .isEqualTo("MUST_BE_FUTURE");
        }

        @Test
        void createInviteLink_byLeagueMember_returnsInsufficientLeagueRole() {
            Long memberId = provisionAndGetId("link-league-member");
            insertLeagueMembership(leagueId, memberId, "MEMBER", "2026-01-01T00:00:00Z");

            authenticatedTester("link-league-member")
                    .document(CREATE_LEAGUE_LINK.formatted(leagueId, ""))
                    .execute()
                    .path("createInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InsufficientLeagueRoleError")
                    .path("createInviteLink.leagueId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(leagueId));
        }

        @Test
        void createInviteLink_byGroupMember_returnsInsufficientGroupRole() {
            Long groupId = insertGroup("link-group");
            Long memberId = provisionAndGetId("link-group-member");
            insertGroupMembership(groupId, memberId, "MEMBER", "2026-01-01T00:00:00Z");

            authenticatedTester("link-group-member")
                    .document("""
                            mutation {
                              createInviteLink(input: { owner: { groupId: %d } }) {
                                __typename
                                ... on InsufficientGroupRoleError { groupId }
                              }
                            }
                            """.formatted(groupId))
                    .execute()
                    .path("createInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InsufficientGroupRoleError")
                    .path("createInviteLink.groupId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(groupId));
        }

        @Test
        void createInviteLink_strangerOnUnlistedLeague_returnsOwnerNotFound() {
            provisionAndGetId("link-stranger");

            authenticatedTester("link-stranger")
                    .document(CREATE_LEAGUE_LINK.formatted(unlistedLeagueId, ""))
                    .execute()
                    .path("createInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InvitationOwnerNotFoundError");
        }

        @Test
        void revokeInviteLink_byAdmin_revokes() {
            Long linkId = insertLeagueInviteLink(leagueId, "link-tok-admin");

            authenticatedTester(adminUserId)
                    .document(REVOKE_LINK.formatted(linkId))
                    .execute()
                    .path("revokeInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("RevokeInviteLinkResponse");
        }

        @Test
        void revokeInviteLink_byStranger_returnsNotFound() {
            Long linkId = insertLeagueInviteLink(leagueId, "link-tok-stranger");
            provisionAndGetId("link-revoke-stranger");

            authenticatedTester("link-revoke-stranger")
                    .document(REVOKE_LINK.formatted(linkId))
                    .execute()
                    .path("revokeInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InviteLinkNotFoundError");
        }

        @Test
        void revokeInviteLink_byLeagueMember_returnsNotFound() {
            Long linkId = insertLeagueInviteLink(leagueId, "link-tok-member");
            Long memberId = provisionAndGetId("link-revoke-member");
            insertLeagueMembership(leagueId, memberId, "MEMBER", "2026-01-01T00:00:00Z");

            authenticatedTester("link-revoke-member")
                    .document(REVOKE_LINK.formatted(linkId))
                    .execute()
                    .path("revokeInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("InviteLinkNotFoundError");
        }

        @Test
        void redeemLeagueLink_firstTime_createsPlayerWithRedeemersDisplayName() {
            insertLeagueInviteLink(unlistedLeagueId, "league-player-token");
            HttpGraphQlTester redeemer = authenticatedTester("link-redeemer");
            provisionUser(redeemer);
            Long redeemerId = getCurrentUserId(redeemer);
            String displayName = redeemer.document("query { me { displayName } }")
                    .execute()
                    .path("me.displayName")
                    .entity(String.class)
                    .get();

            redeemer.document("""
                            mutation {
                              redeemInviteLink(input: { token: "league-player-token" }) { __typename }
                            }
                            """)
                    .execute()
                    .path("redeemInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("RedeemInviteLinkResponse");

            String playerDisplayName = runInSession(conn -> {
                try (var stmt = conn.prepareStatement(
                        "SELECT display_name FROM league_player WHERE league_id = ? AND user_id = ?")) {
                    stmt.setLong(1, unlistedLeagueId);
                    stmt.setLong(2, redeemerId);
                    try (var rs = stmt.executeQuery()) {
                        return rs.next() ? rs.getString(1) : null;
                    }
                }
            });
            assertThat(playerDisplayName).isEqualTo(displayName);
        }

        private Long insertLeagueInviteLink(Long ownerLeagueId, String token) {
            return runInSession(conn -> {
                try (var stmt = conn.prepareStatement("INSERT INTO invite_link (owner_type, owner_id, created_by_id,"
                        + " token) VALUES ('LEAGUE', ?, ?, ?) RETURNING id")) {
                    stmt.setLong(1, ownerLeagueId);
                    stmt.setLong(2, adminUserInternalId);
                    stmt.setString(3, token);
                    try (var rs = stmt.executeQuery()) {
                        rs.next();
                        return rs.getLong(1);
                    }
                }
            });
        }

        private Long provisionAndGetId(String keycloakSub) {
            HttpGraphQlTester tester = authenticatedTester(keycloakSub);
            provisionUser(tester);
            return getCurrentUserId(tester);
        }
    }

    // =========================================================================
    // resolveInvite previews (anonymous-OK)
    // =========================================================================

    @Nested
    class Preview {

        private static final String RESOLVE_INVITE = """
                query {
                  resolveInvite(token: "%s") {
                    ownerName
                    ownerType
                    sport
                    memberCount
                    invitedByUser { id }
                    displayAdmins { id }
                  }
                }
                """;

        @Test
        void invitationToken_previewHasOwnerSportCountsInviterAndAdmins() {
            Long memberA = provisionAndGetId("pv-member-a");
            Long memberB = provisionAndGetId("pv-member-b");
            insertLeagueMembership(leagueId, adminUserInternalId, "ADMIN", "2026-01-01T00:00:00Z");
            insertLeagueMembership(leagueId, memberA, "MEMBER", "2026-01-02T00:00:00Z");
            insertLeagueMembership(leagueId, memberB, "MEMBER", "2026-01-03T00:00:00Z");
            insertInvitation(null, "someone@example.com", "pv-token");

            authenticatedTester("pv-member-a")
                    .document(RESOLVE_INVITE.formatted("pv-token"))
                    .execute()
                    .path("resolveInvite.ownerName")
                    .entity(String.class)
                    .isEqualTo("league-under-test")
                    .path("resolveInvite.ownerType")
                    .entity(String.class)
                    .isEqualTo("LEAGUE")
                    .path("resolveInvite.sport")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("resolveInvite.memberCount")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("resolveInvite.invitedByUser.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(adminUserInternalId))
                    .path("resolveInvite.displayAdmins[*].id")
                    .entityList(String.class)
                    .containsExactly(String.valueOf(adminUserInternalId));
        }

        @Test
        void inviteLinkToken_groupPreview_coarsensMemberCount() {
            Long groupId = insertGroup("preview-group");
            insertGroupMembership(groupId, adminUserInternalId, "ADMIN", "2026-01-01T00:00:00Z");
            for (int i = 0; i < 6; i++) {
                insertGroupMembership(
                        groupId, provisionAndGetId("pv-grp-" + i), "MEMBER", "2026-02-0" + (i + 1) + "T00:00:00Z");
            }
            insertGroupInviteLink(groupId, "pv-link-token");

            graphQlTester
                    .document(RESOLVE_INVITE.formatted("pv-link-token"))
                    .execute()
                    .path("resolveInvite.ownerName")
                    .entity(String.class)
                    .isEqualTo("preview-group")
                    .path("resolveInvite.ownerType")
                    .entity(String.class)
                    .isEqualTo("GROUP")
                    .path("resolveInvite.memberCount")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("resolveInvite.displayAdmins[*].id")
                    .entityList(String.class)
                    .containsExactly(String.valueOf(adminUserInternalId));
        }

        @Test
        void resolveInvite_invitationToken_kindInvitation() {
            insertLeagueMembership(leagueId, adminUserInternalId, "ADMIN", "2026-01-01T00:00:00Z");
            String token = "kind-invitee-token";
            insertInvitation(null, "kind-invitee@example.com", token);

            graphQlTester
                    .document(RESOLVE_KIND.formatted(token))
                    .execute()
                    .path("resolveInvite.kind")
                    .entity(String.class)
                    .isEqualTo("INVITATION")
                    .path("resolveInvite.status")
                    .entity(String.class)
                    .isEqualTo("SENT");
        }

        @Test
        void resolveInvite_linkToken_kindInviteLink() {
            String token = createLeagueLink(leagueId, ", maxUses: 3");

            graphQlTester
                    .document(RESOLVE_KIND.formatted(token))
                    .execute()
                    .path("resolveInvite.kind")
                    .entity(String.class)
                    .isEqualTo("INVITE_LINK")
                    .path("resolveInvite.status")
                    .entity(String.class)
                    .isEqualTo("SENT");
        }

        @Test
        void resolveInvite_exhaustedLink_isNull() {
            Long unlistedLeagueId = insertLeague(organizationId, adminUserInternalId, "exhausted-league", "UNLISTED");
            String token = createLeagueLink(unlistedLeagueId, ", maxUses: 1");
            HttpGraphQlTester redeemer = authenticatedTester("exhaust-redeemer");
            provisionUser(redeemer);
            redeemer.document("""
                            mutation {
                              redeemInviteLink(input: { token: "%s" }) { __typename }
                            }
                            """.formatted(token))
                    .execute()
                    .path("redeemInviteLink.__typename")
                    .entity(String.class)
                    .isEqualTo("RedeemInviteLinkResponse");

            graphQlTester
                    .document(RESOLVE_KIND.formatted(token))
                    .execute()
                    .errors()
                    .verify()
                    .path("resolveInvite")
                    .valueIsNull();
        }

        private static final String RESOLVE_KIND = """
                query {
                  resolveInvite(token: "%s") { kind status }
                }
                """;

        private String createLeagueLink(Long ownerLeagueId, String extraArgs) {
            return authenticatedTester(adminUserId)
                    .document("""
                            mutation {
                              createInviteLink(input: { owner: { leagueId: %d }%s }) {
                                ... on CreateInviteLinkResponse { token }
                              }
                            }
                            """.formatted(ownerLeagueId, extraArgs))
                    .execute()
                    .path("createInviteLink.token")
                    .entity(String.class)
                    .get();
        }

        @Test
        void anonymousCaller_getsPreviewWithoutErrors() {
            insertLeagueMembership(leagueId, adminUserInternalId, "ADMIN", "2026-01-01T00:00:00Z");
            insertInvitation(null, "someone@example.com", "pv-anon-token");

            graphQlTester
                    .document(RESOLVE_INVITE.formatted("pv-anon-token"))
                    .execute()
                    .errors()
                    .verify()
                    .path("resolveInvite.displayAdmins")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        private Long provisionAndGetId(String keycloakSub) {
            HttpGraphQlTester tester = authenticatedTester(keycloakSub);
            provisionUser(tester);
            return getCurrentUserId(tester);
        }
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
        return insertLeague(orgId, creatorUserId, slug, "PUBLIC");
    }

    private Long insertLeague(Long orgId, Long creatorUserId, String slug, String visibility) {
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
                            + " chat_room_id, created_by_id, visibility)"
                            + " VALUES (?, ?, ?, 'BASKETBALL', 'UTC', ?, ?, ?) RETURNING id")) {
                stmt.setLong(1, orgId);
                stmt.setString(2, slug);
                stmt.setString(3, slug);
                stmt.setLong(4, chatRoomId);
                stmt.setLong(5, creatorUserId);
                stmt.setString(6, visibility);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    private void insertLeagueMembership(Long leagueId, Long userId, String role, String acceptedAt) {
        insertMembership("league_membership", "league_id", leagueId, userId, role, acceptedAt);
    }

    private void insertGroupMembership(Long groupId, Long userId, String role, String acceptedAt) {
        insertMembership("group_membership", "group_id", groupId, userId, role, acceptedAt);
    }

    private void insertMembership(
            String table, String ownerColumn, Long ownerId, Long userId, String role, String acceptedAt) {
        runInSession(conn -> {
            try (var stmt = conn.prepareStatement("INSERT INTO " + table + " (" + ownerColumn
                    + ", user_id, role, accepted_at) VALUES (?, ?, ?, ?)")) {
                stmt.setLong(1, ownerId);
                stmt.setLong(2, userId);
                stmt.setString(3, role);
                stmt.setObject(4, Instant.parse(acceptedAt).atOffset(ZoneOffset.UTC));
                stmt.executeUpdate();
                return null;
            }
        });
    }

    private Long insertGroup(String slug) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("INSERT INTO casual_group (slug, name, sport_type, timezone,"
                    + " created_by_id) VALUES (?, ?, 'BASKETBALL', 'UTC', ?) RETURNING id")) {
                stmt.setString(1, slug);
                stmt.setString(2, slug);
                stmt.setLong(3, adminUserInternalId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    private void insertGroupInviteLink(Long groupId, String token) {
        runInSession(conn -> {
            try (var stmt = conn.prepareStatement(
                    "INSERT INTO invite_link (owner_type, owner_id, created_by_id, token) VALUES ('GROUP', ?, ?, ?)")) {
                stmt.setLong(1, groupId);
                stmt.setLong(2, adminUserInternalId);
                stmt.setString(3, token);
                stmt.executeUpdate();
                return null;
            }
        });
    }

    /** Inserts a SENT, unexpired LEAGUE invitation for exactly one of {@code inviteeUserId} / {@code email}. */
    private void insertInvitation(Long inviteeUserId, String email, String token) {
        insertInvitation(
                leagueId, inviteeUserId, email, token, "SENT", Instant.now().plus(7, ChronoUnit.DAYS));
    }

    /** Inserts a LEAGUE invitation in the given status for exactly one of {@code inviteeUserId} / {@code email}. */
    private Long insertInvitation(
            Long ownerLeagueId, Long inviteeUserId, String email, String token, String status, Instant expiresAt) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("INSERT INTO invitation (owner_type, owner_id, email,"
                    + " invitee_user_id, invited_by_id, role, token, expires_at, status)"
                    + " VALUES ('LEAGUE', ?, ?, ?, ?, 'MEMBER', ?, ?, ?) RETURNING id")) {
                stmt.setLong(1, ownerLeagueId);
                if (email != null) {
                    stmt.setString(2, email);
                } else {
                    stmt.setNull(2, Types.VARCHAR);
                }
                if (inviteeUserId != null) {
                    stmt.setLong(3, inviteeUserId);
                } else {
                    stmt.setNull(3, Types.BIGINT);
                }
                stmt.setLong(4, adminUserInternalId);
                stmt.setString(5, token);
                stmt.setObject(6, expiresAt.atOffset(ZoneOffset.UTC));
                stmt.setString(7, status);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    private long countInvitations() {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT count(*) FROM invitation");
                    var rs = stmt.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        });
    }

    private String invitationStatus(Long invitationId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT status FROM invitation WHERE id = ?")) {
                stmt.setLong(1, invitationId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getString(1);
                }
            }
        });
    }

    /** SENT invitations for {@code inviteeId} on the league under test. */
    private long sentInvitationCount(Long inviteeId) {
        return runInSession(conn -> {
            try (var stmt = conn.prepareStatement("SELECT count(*) FROM invitation WHERE owner_type = 'LEAGUE'"
                    + " AND owner_id = ? AND invitee_user_id = ? AND status = 'SENT'")) {
                stmt.setLong(1, leagueId);
                stmt.setLong(2, inviteeId);
                try (var rs = stmt.executeQuery()) {
                    rs.next();
                    return rs.getLong(1);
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
