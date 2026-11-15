package com.wilton.playground.league.shared.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.league.exception.EmailInvitationsUnavailableException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvitationAlreadyRespondedException;
import com.wilton.playground.league.exception.InvitationBatchCapExceededException;
import com.wilton.playground.league.exception.InvitationNotFoundException;
import com.wilton.playground.league.exception.InvitationRecipientMismatchException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.controller.converter.InvitePreviewToInvitePreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InvitePreviewGraphQLDto;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.InviteTokenKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.dto.InvitePreview;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.convert.ConversionService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(InvitationController.class)
class InvitationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private InvitationService invitationService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Invitation buildInvitation(Long id, OwnerType ownerType, Long ownerId) {
        Invitation inv = new Invitation();
        inv.setId(id);
        inv.setOwnerType(ownerType);
        inv.setOwnerId(ownerId);
        inv.setRole(MembershipRole.MEMBER);
        inv.setStatus(InvitationStatus.SENT);
        inv.setToken("tok-" + id);
        inv.setInvitedById(1L);
        inv.setInviteeUserId(42L);
        inv.setExpiresAt(Instant.parse("2026-05-01T00:00:00Z"));
        inv.setSentAt(Instant.parse("2026-04-01T00:00:00Z"));
        inv.setLastEventAt(inv.getSentAt());
        return inv;
    }

    private void stubInvitationConverter() {
        when(conversionService.convert(any(Invitation.class), eq(InvitationGraphQLDto.class)))
                .thenAnswer(a -> {
                    Invitation inv = a.getArgument(0);
                    return new InvitationGraphQLDto(
                            inv.getId(),
                            inv.getOwnerType(),
                            inv.getOwnerId(),
                            inv.getEmail(),
                            inv.getInviteeUserId(),
                            inv.getInvitedById(),
                            inv.getRole(),
                            inv.getStatus(),
                            inv.getAcceptedByUserId(),
                            inv.getExpiresAt(),
                            inv.getSentAt(),
                            inv.getLastEventAt());
                });
    }

    private void stubRequestConverter() {
        when(conversionService.convert(any(), eq(SendInvitationsRequest.class)))
                .thenAnswer(a -> new SendInvitationsRequest(OwnerType.LEAGUE, 10L, List.of(), MembershipRole.MEMBER));
    }

    // =========================================================================
    // sendInvitations
    // =========================================================================

    @Test
    void sendInvitations_success_returnsSendInvitationsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubInvitationConverter();
        stubRequestConverter();

        Invitation inv = buildInvitation(10L, OwnerType.LEAGUE, 10L);
        when(invitationService.sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class)))
                .thenReturn(new SendInvitationsResult(List.of(inv), List.of("email:dup@x.com")));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on SendInvitationsResponse {
                              invitations { id status }
                              skippedDuplicates
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("SendInvitationsResponse")
                .path("sendInvitations.invitations[0].id")
                .entity(String.class)
                .isEqualTo("10")
                .path("sendInvitations.skippedDuplicates[0]")
                .entity(String.class)
                .isEqualTo("email:dup@x.com");
    }

    @Test
    void sendInvitations_emailUnavailable_mapsTypedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        when(invitationService.sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new EmailInvitationsUnavailableException());

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on EmailInvitationsUnavailableError { message }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("EmailInvitationsUnavailableError")
                .path("sendInvitations.message")
                .entity(String.class)
                .isEqualTo(
                        "Email invitations are not available yet. Invite existing users by id or share an invite link.");
    }

    @Test
    void sendInvitations_batchCapExceeded_returnsBatchCapError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        when(invitationService.sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new InvitationBatchCapExceededException(201, 200));

        // Build 201 recipients inline in the mutation document.
        String recipientsJson = IntStream.range(0, 201)
                .mapToObj(i -> "{ email: \"u" + i + "@example.com\" }")
                .collect(java.util.stream.Collectors.joining(", "));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [%s]
                          }) {
                            __typename
                            ... on InvitationBatchCapExceededError {
                              submittedCount
                              maxCount
                            }
                          }
                        }
                        """.formatted(recipientsJson))
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("InvitationBatchCapExceededError")
                .path("sendInvitations.submittedCount")
                .entity(Integer.class)
                .isEqualTo(201)
                .path("sendInvitations.maxCount")
                .entity(Integer.class)
                .isEqualTo(200);
    }

    @Test
    void sendInvitations_rateLimited_returnsRateLimitError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        when(invitationService.sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class)))
                .thenThrow(new RateLimitException("limit", 3_500_000_000L));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on RateLimitError {
                              retryAfterSeconds
                            }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("RateLimitError")
                .path("sendInvitations.retryAfterSeconds")
                .entity(Integer.class)
                .isEqualTo(4);
    }

    @Test
    void sendInvitations_recipientOneOfViolation_returnsGraphQLValidationError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        // @oneOf inputs must have EXACTLY one field set. Supplying both should be rejected
        // at the GraphQL layer before the service is invoked.
        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ userId: 42, email: "a@example.com" }]
                          }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .errors()
                .expect(e -> !e.getMessage().isEmpty());
    }

    // =========================================================================
    // acceptInvitation
    // =========================================================================

    @Test
    void acceptInvitation_byId_success() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubInvitationConverter();

        Invitation inv = buildInvitation(10L, OwnerType.LEAGUE, 10L);
        inv.setStatus(InvitationStatus.ACCEPTED);
        inv.setAcceptedByUserId(42L);
        when(invitationService.acceptInvitation(any(), any(PlaygroundPrincipal.class)))
                .thenReturn(inv);

        graphQlTester
                .document("""
                        mutation {
                          acceptInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on AcceptInvitationResponse {
                              invitation { id status }
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("AcceptInvitationResponse")
                .path("acceptInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    @Test
    void acceptInvitation_notFound_returnsInvitationNotFoundError() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InvitationNotFoundException(99L))
                .when(invitationService)
                .acceptInvitation(any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          acceptInvitation(input: { invitationId: 99 }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationNotFoundError");
    }

    @Test
    void acceptInvitation_alreadyResponded_returnsAlreadyRespondedError() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InvitationAlreadyRespondedException(10L, InvitationStatus.ACCEPTED))
                .when(invitationService)
                .acceptInvitation(any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          acceptInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on InvitationAlreadyRespondedError {
                              currentStatus
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationAlreadyRespondedError")
                .path("acceptInvitation.currentStatus")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    @Test
    void acceptInvitation_recipientMismatch_mapsToTypedError() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InvitationRecipientMismatchException())
                .when(invitationService)
                .acceptInvitation(any(), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          acceptInvitation(input: { token: "tok-10" }) {
                            __typename
                            ... on InvitationRecipientMismatchError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("acceptInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationRecipientMismatchError")
                .path("acceptInvitation.message")
                .entity(String.class)
                .isEqualTo("This invitation was sent to a different account.");
    }

    @Test
    void acceptInvitation_leagueArchived_mapsToInvitationOwnerArchivedError_withoutId() {
        assertAcceptArchivedAnswer(
                new LeagueArchivedException(777L),
                "LEAGUE",
                "This league is archived and isn't accepting new members.");
    }

    @Test
    void acceptInvitation_groupArchived_mapsToInvitationOwnerArchivedError_withoutId() {
        assertAcceptArchivedAnswer(
                new GroupArchivedException(777L), "GROUP", "This group is archived and isn't accepting new members.");
    }

    /** The answer is the fixed copy and the owner type only: the exception's owner id (777) never reaches it. */
    private void assertAcceptArchivedAnswer(RuntimeException exception, String ownerType, String message) {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        doThrow(exception).when(invitationService).acceptInvitation(any(), any(PlaygroundPrincipal.class));

        Map<String, Object> answer = graphQlTester
                .document("""
                        mutation {
                          acceptInvitation(input: { invitationId: 10 }) {
                            __typename
                            ... on Error { message }
                            ... on InvitationOwnerArchivedError { ownerType }
                          }
                        }
                        """)
                .execute()
                .path("acceptInvitation")
                .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                .get();

        assertThat(answer)
                .containsOnlyKeys("__typename", "message", "ownerType")
                .containsEntry("__typename", "InvitationOwnerArchivedError")
                .containsEntry("message", message)
                .containsEntry("ownerType", ownerType);
        assertThat(answer.toString()).doesNotContain("777");
    }

    @Test
    void acceptInvitation_oneOfViolation_returnsGraphQLValidationError() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        graphQlTester
                .document("""
                        mutation {
                          acceptInvitation(input: { invitationId: 10, token: "t" }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .errors()
                .expect(e -> !e.getMessage().isEmpty());
    }

    // =========================================================================
    // declineInvitation
    // =========================================================================

    @Test
    void declineInvitation_success() {
        var principal = TestConstants.principal(42L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubInvitationConverter();

        Invitation inv = buildInvitation(10L, OwnerType.LEAGUE, 10L);
        inv.setStatus(InvitationStatus.DECLINED);
        when(invitationService.declineInvitation(eq(10L), any(PlaygroundPrincipal.class)))
                .thenReturn(inv);

        graphQlTester
                .document("""
                        mutation {
                          declineInvitation(invitationId: 10) {
                            __typename
                            ... on DeclineInvitationResponse {
                              invitation { id status }
                            }
                          }
                        }
                        """)
                .execute()
                .path("declineInvitation.__typename")
                .entity(String.class)
                .isEqualTo("DeclineInvitationResponse")
                .path("declineInvitation.invitation.status")
                .entity(String.class)
                .isEqualTo("DECLINED");
    }

    @Test
    void declineInvitation_recipientMismatch_mapsToTypedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InvitationRecipientMismatchException())
                .when(invitationService)
                .declineInvitation(eq(10L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          declineInvitation(invitationId: 10) {
                            __typename
                            ... on InvitationRecipientMismatchError { message }
                          }
                        }
                        """)
                .execute()
                .path("declineInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InvitationRecipientMismatchError")
                .path("declineInvitation.message")
                .entity(String.class)
                .isEqualTo("This invitation was sent to a different account.");
    }

    // =========================================================================
    // Typed role errors (send / resend / revoke)
    // =========================================================================

    @Test
    void sendInvitations_insufficientLeagueRole_mapsToTypedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                .when(invitationService)
                .sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on InsufficientLeagueRoleError { leagueId }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("sendInvitations.leagueId")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void sendInvitations_insufficientGroupRole_mapsToTypedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        doThrow(new InsufficientGroupRoleException(11L, "GROUP_ADMIN"))
                .when(invitationService)
                .sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { groupId: 11 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on InsufficientGroupRoleError { groupId }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError")
                .path("sendInvitations.groupId")
                .entity(String.class)
                .isEqualTo("11");
    }

    /** Send echoes the INPUT owner id, not the id inside the exception. */
    @Test
    void sendInvitations_leagueArchived_echoesInputLeagueId() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        doThrow(new LeagueArchivedException(999L))
                .when(invitationService)
                .sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on LeagueArchivedError { message leagueId }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("sendInvitations.leagueId")
                .entity(String.class)
                .isEqualTo("10")
                .path("sendInvitations.message")
                .entity(String.class)
                .isEqualTo("League 999 is archived");
    }

    @Test
    void sendInvitations_groupArchived_echoesInputGroupId() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        doThrow(new GroupArchivedException(999L))
                .when(invitationService)
                .sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { groupId: 11 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                            ... on GroupArchivedError { groupId }
                          }
                        }
                        """)
                .execute()
                .path("sendInvitations.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("sendInvitations.groupId")
                .entity(String.class)
                .isEqualTo("11");
    }

    /** Resend's input is an invitation id, so the owner id comes from the exception. */
    @Test
    void resendInvitation_leagueArchived_echoesExceptionLeagueId() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new LeagueArchivedException(77L))
                .when(invitationService)
                .resendInvitation(eq(5L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          resendInvitation(invitationId: 5) {
                            __typename
                            ... on LeagueArchivedError { leagueId }
                          }
                        }
                        """)
                .execute()
                .path("resendInvitation.__typename")
                .entity(String.class)
                .isEqualTo("LeagueArchivedError")
                .path("resendInvitation.leagueId")
                .entity(String.class)
                .isEqualTo("77");
    }

    @Test
    void resendInvitation_groupArchived_echoesExceptionGroupId() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new GroupArchivedException(88L))
                .when(invitationService)
                .resendInvitation(eq(5L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          resendInvitation(invitationId: 5) {
                            __typename
                            ... on GroupArchivedError { groupId }
                          }
                        }
                        """)
                .execute()
                .path("resendInvitation.__typename")
                .entity(String.class)
                .isEqualTo("GroupArchivedError")
                .path("resendInvitation.groupId")
                .entity(String.class)
                .isEqualTo("88");
    }

    @Test
    void resendInvitation_insufficientLeagueRole_mapsToTypedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                .when(invitationService)
                .resendInvitation(eq(5L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          resendInvitation(invitationId: 5) {
                            __typename
                            ... on InsufficientLeagueRoleError { leagueId }
                          }
                        }
                        """)
                .execute()
                .path("resendInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientLeagueRoleError")
                .path("resendInvitation.leagueId")
                .entity(String.class)
                .isEqualTo("10");
    }

    @Test
    void revokeInvitation_insufficientGroupRole_mapsToTypedError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());

        doThrow(new InsufficientGroupRoleException(11L, "GROUP_ADMIN"))
                .when(invitationService)
                .revokeInvitation(eq(5L), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          revokeInvitation(invitationId: 5) {
                            __typename
                            ... on InsufficientGroupRoleError { groupId }
                          }
                        }
                        """)
                .execute()
                .path("revokeInvitation.__typename")
                .entity(String.class)
                .isEqualTo("InsufficientGroupRoleError")
                .path("revokeInvitation.groupId")
                .entity(String.class)
                .isEqualTo("11");
    }

    // =========================================================================
    // Cerbos denial propagation
    // =========================================================================

    @Test
    void sendInvitations_cerbosDenial_returnsForbiddenGraphQLError() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);
        stubNoBlockedUsers(principal.id());
        stubRequestConverter();

        doThrow(new org.springframework.security.access.AccessDeniedException("denied"))
                .when(invitationService)
                .sendInvitations(any(SendInvitationsRequest.class), any(PlaygroundPrincipal.class));

        graphQlTester
                .document("""
                        mutation {
                          sendInvitations(input: {
                            owner: { leagueId: 10 },
                            recipients: [{ email: "a@example.com" }]
                          }) {
                            __typename
                          }
                        }
                        """)
                .execute()
                .errors()
                .expect(error -> error.getErrorType() != null
                        && "FORBIDDEN".equals(error.getErrorType().toString()));
    }

    // =========================================================================
    // resolveInvite
    // =========================================================================

    @Test
    void resolveInvite_unknownToken_returnsNull() {
        when(invitationService.resolveInvite("x")).thenReturn(Optional.empty());

        graphQlTester.document("""
                        query {
                          resolveInvite(token: "x") {
                            ownerType
                          }
                        }
                        """).execute().path("resolveInvite").valueIsNull();
    }

    @Test
    void resolveInvite_mapsOwnerArchived() {
        InvitePreview preview = new InvitePreview(
                "Old League",
                OwnerType.LEAGUE,
                10L,
                null,
                5,
                null,
                List.of(),
                InviteTokenKind.INVITE_LINK,
                InvitationStatus.REVOKED,
                null,
                null,
                true);
        when(invitationService.resolveInvite("lnk")).thenReturn(Optional.of(preview));
        // ConversionService is a mock here; route it through the real converter under test.
        when(conversionService.convert(any(InvitePreview.class), eq(InvitePreviewGraphQLDto.class)))
                .thenReturn(new InvitePreviewToInvitePreviewGraphQLDto().convert(preview));

        graphQlTester
                .document("""
                        query {
                          resolveInvite(token: "lnk") {
                            ownerArchived
                            status
                          }
                        }
                        """)
                .execute()
                .path("resolveInvite.ownerArchived")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("resolveInvite.status")
                .entity(String.class)
                .isEqualTo("REVOKED");
    }

    @SuppressWarnings("unused")
    private List<String> filler() {
        return new ArrayList<>();
    }
}
