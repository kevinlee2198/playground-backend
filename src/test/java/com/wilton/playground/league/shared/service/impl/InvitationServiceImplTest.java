package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.EmailInvitationsUnavailableException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvitationAlreadyRespondedException;
import com.wilton.playground.league.exception.InvitationBatchCapExceededException;
import com.wilton.playground.league.exception.InvitationExpiredException;
import com.wilton.playground.league.exception.InvitationNotFoundException;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InvitationRecipientMismatchException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.api.GroupMembershipFacade;
import com.wilton.playground.league.shared.api.LeagueMembershipFacade;
import com.wilton.playground.league.shared.api.LeaguePlayerFacade;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.InviteTokenKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.event.InvitationAcceptedEvent;
import com.wilton.playground.league.shared.event.InvitationDeclinedEvent;
import com.wilton.playground.league.shared.event.InvitationSentEvent;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.InvitationOwnerReadGate;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.InvitationRecipient;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class InvitationServiceImplTest {

    private static final Long SENDER_ID = 1L;
    private static final Long INVITEE_ID = 42L;

    @Mock
    private EntityManager entityManager;

    @Mock
    private InvitationRepository invitationRepository;

    @Mock
    private InviteLinkRepository inviteLinkRepository;

    @Mock
    private LeagueRateLimiter rateLimiter;

    @Mock
    private LeagueMembershipFacade leagueMembershipFacade;

    @Mock
    private GroupMembershipFacade groupMembershipFacade;

    @Mock
    private LeaguePlayerFacade leaguePlayerFacade;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private InvitationOwnerReadGate ownerReadGate;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private LeagueMembershipRepository leagueMembershipRepository;

    @Mock
    private GroupMembershipRepository groupMembershipRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private InvitationServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new InvitationServiceImpl(
                entityManager,
                invitationRepository,
                inviteLinkRepository,
                rateLimiter,
                leagueMembershipFacade,
                groupMembershipFacade,
                leaguePlayerFacade,
                permissionContext,
                ownerReadGate,
                ownerArchiveGate,
                playgroundUserService,
                leagueRepository,
                groupRepository,
                leagueMembershipRepository,
                groupMembershipRepository,
                eventPublisher);

        // Default: repository save returns the argument unchanged so the service can read back
        // the persisted row. Tests override when a specific id is needed.
        when(invitationRepository.save(any(Invitation.class))).thenAnswer(inv -> inv.getArgument(0));
        // Default: Cerbos and the owner read gate allow everything. Denial tests override them.
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
        doNothing().when(permissionContext).requireReadable(any(), any(), any());
        doNothing().when(ownerReadGate).requireReadable(any(), any(), any(), any());
        doNothing().when(permissionContext).assertOwnerAdmin(any(), any(), any(), any(), any());
    }

    private static PlaygroundPrincipal principal(Long id) {
        return new PlaygroundPrincipal(
                id,
                "user" + id,
                "user" + id + "@example.com",
                "First",
                "Last",
                "User " + id,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    /** The locked re-read of {@code invitation} finds the status a concurrent request committed. */
    private void reReadAs(Invitation invitation, InvitationStatus committed) {
        reReadAfter(invitation, row -> row.setStatus(committed));
    }

    /** The locked re-read of {@code invitation} finds the row with {@code committedChange} applied. */
    private void reReadAfter(Invitation invitation, Consumer<Invitation> committedChange) {
        doAnswer(call -> {
                    committedChange.accept(invitation);
                    return null;
                })
                .when(entityManager)
                .refresh(invitation, LockModeType.PESSIMISTIC_WRITE);
    }

    @Nested
    class ExpireOverdueInvitations {

        @Test
        void bulkExpiresSentRowsPastTheGivenInstant() {
            Instant now = Instant.parse("2026-06-01T12:00:00Z");
            when(invitationRepository.expireOverdue(InvitationStatus.SENT, InvitationStatus.EXPIRED, now))
                    .thenReturn(3);

            assertThat(service.expireOverdueInvitations(now)).isEqualTo(3);
        }
    }

    // =========================================================================
    // sendInvitations
    // =========================================================================

    @Nested
    class SendInvitations {

        @Test
        void batchCapExceeded_throwsBatchCapException() {
            List<InvitationRecipient> recipients = IntStream.range(0, 201)
                    .mapToObj(i -> new InvitationRecipient(null, "user" + i + "@example.com"))
                    .toList();
            SendInvitationsRequest request =
                    new SendInvitationsRequest(OwnerType.LEAGUE, 10L, recipients, MembershipRole.MEMBER);

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(InvitationBatchCapExceededException.class)
                    .hasMessageContaining("200");
        }

        @Test
        void withinBatchDuplicates_areCollapsed() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE,
                    10L,
                    List.of(
                            new InvitationRecipient(41L, null),
                            new InvitationRecipient(41L, null),
                            new InvitationRecipient(42L, null),
                            new InvitationRecipient(42L, null)),
                    MembershipRole.MEMBER);

            when(invitationRepository.findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(
                            any(), any(), any(), eq(InvitationStatus.SENT)))
                    .thenReturn(Optional.empty());

            SendInvitationsResult result = service.sendInvitations(request, principal(SENDER_ID));

            // Two unique recipients survive, two are skipped.
            assertThat(result.invitations()).hasSize(2);
            assertThat(result.skippedDuplicateKeys()).hasSize(2);
            // Rate-limit consumption uses the unique-count, not the raw count.
            verify(rateLimiter).tryConsumeOrThrow("sendInvitations:1:10", 2);
        }

        @Test
        void rateLimitExhausted_throwsRateLimitException() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE, 10L, List.of(new InvitationRecipient(42L, null)), MembershipRole.MEMBER);

            doThrow(new RateLimitException("limit", 1_500_000_000L))
                    .when(rateLimiter)
                    .tryConsumeOrThrow(anyString(), anyInt());

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(RateLimitException.class);
            verify(invitationRepository, never()).save(any());
        }

        @Test
        void priorSentInvitation_isAutoRevoked() {
            Invitation prior = priorSentInvitation();

            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE, 10L, List.of(new InvitationRecipient(42L, null)), MembershipRole.MEMBER);

            service.sendInvitations(request, principal(SENDER_ID));

            assertThat(prior.getStatus()).isEqualTo(InvitationStatus.REVOKED);
            // The prior row is locked and re-read before its revoke. The revoke is flushed before the new row is
            // saved: Hibernate flushes inserts before updates, so a deferred revoke would leave the prior row SENT
            // when the new row hits the pending unique index.
            InOrder order = inOrder(entityManager, invitationRepository);
            order.verify(entityManager).refresh(prior, LockModeType.PESSIMISTIC_WRITE);
            order.verify(invitationRepository).saveAndFlush(prior);
            order.verify(invitationRepository)
                    .save(argThat((Invitation saved) -> saved != prior && saved.getStatus() == InvitationStatus.SENT));
            verify(invitationRepository, times(1)).save(any(Invitation.class));
        }

        /** The invitee accepted the prior row after the lookup: the accept stands and the new row is still sent. */
        @Test
        void priorAnsweredBeforeTheLock_isLeftAlone_newInvitationStillSent() {
            Invitation prior = priorSentInvitation();
            reReadAs(prior, InvitationStatus.ACCEPTED);
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE, 10L, List.of(new InvitationRecipient(42L, null)), MembershipRole.MEMBER);

            SendInvitationsResult result = service.sendInvitations(request, principal(SENDER_ID));

            assertThat(prior.getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
            verify(invitationRepository, never()).saveAndFlush(any());
            assertThat(result.invitations()).singleElement().satisfies(sent -> {
                assertThat(sent).isNotSameAs(prior);
                assertThat(sent.getStatus()).isEqualTo(InvitationStatus.SENT);
            });
        }

        @Test
        void persistsInvitationsWithTokenAndExpiry() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.GROUP, 11L, List.of(new InvitationRecipient(42L, null)), MembershipRole.ADMIN);

            SendInvitationsResult result = service.sendInvitations(request, principal(SENDER_ID));

            assertThat(result.invitations()).hasSize(1);
            Invitation persisted = result.invitations().get(0);
            assertThat(persisted.getOwnerType()).isEqualTo(OwnerType.GROUP);
            assertThat(persisted.getOwnerId()).isEqualTo(11L);
            assertThat(persisted.getInviteeUserId()).isEqualTo(42L);
            assertThat(persisted.getStatus()).isEqualTo(InvitationStatus.SENT);
            assertThat(persisted.getRole()).isEqualTo(MembershipRole.ADMIN);
            assertThat(persisted.getToken()).isNotBlank();
            assertThat(persisted.getExpiresAt()).isAfter(Instant.now());
            verify(eventPublisher)
                    .publishEvent(new InvitationSentEvent(persisted.getId(), OwnerType.GROUP, 11L, 42L, SENDER_ID));
        }

        @Test
        void emailRecipient_rejectedBeforeAnyWrite() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE,
                    10L,
                    List.of(new InvitationRecipient(42L, null), new InvitationRecipient(null, "a@b.com")),
                    MembershipRole.MEMBER);

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(EmailInvitationsUnavailableException.class);

            verify(invitationRepository, never()).save(any());
            verify(rateLimiter, never()).tryConsumeOrThrow(any(), anyInt());
            verify(eventPublisher, never()).publishEvent(any(Object.class));
        }

        @Test
        void emailRecipient_nonAdmin_getsAccessDeniedNotEmailError() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE, 10L, List.of(new InvitationRecipient(null, "a@b.com")), MembershipRole.MEMBER);
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.SEND));

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
        }

        @Test
        void cerbosDenies_throwsInsufficientLeagueRole() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE,
                    10L,
                    List.of(new InvitationRecipient(null, "a@example.com")),
                    MembershipRole.MEMBER);
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.SEND));

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class)
                    .extracting(e -> ((InsufficientLeagueRoleException) e).getLeagueId())
                    .isEqualTo(10L);
            verify(invitationRepository, never()).save(any());
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
        }

        @Test
        void cerbosDeniesOnGroup_throwsInsufficientGroupRole() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.GROUP, 11L, List.of(new InvitationRecipient(42L, null)), MembershipRole.MEMBER);
            doThrow(new InsufficientGroupRoleException(11L, "GROUP_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.SEND));

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(InsufficientGroupRoleException.class);
        }

        @Test
        void unreadableOwner_throwsOwnerNotFoundBeforeTheSendCheck() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE,
                    10L,
                    List.of(new InvitationRecipient(null, "a@example.com")),
                    MembershipRole.MEMBER);
            doThrow(new InvitationOwnerNotFoundException(OwnerType.LEAGUE, 10L))
                    .when(ownerReadGate)
                    .requireReadable(eq(OwnerType.LEAGUE), eq(10L), any(), any());

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(InvitationOwnerNotFoundException.class);
            verify(permissionContext, never()).assertOwnerAdmin(any(), any(), any(), any(), any());
            verify(invitationRepository, never()).save(any());
        }

        @Test
        void archived_admin_throwsLeagueArchived_beforeCapAndEmailChecks() {
            List<InvitationRecipient> recipients = IntStream.range(0, 201)
                    .mapToObj(i -> new InvitationRecipient(null, "user" + i + "@example.com"))
                    .toList();
            SendInvitationsRequest request =
                    new SendInvitationsRequest(OwnerType.LEAGUE, 10L, recipients, MembershipRole.MEMBER);
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(LeagueArchivedException.class);
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
            verify(invitationRepository, never()).save(any());
            verify(invitationRepository, never())
                    .findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(any(), any(), any(), any());
        }

        @Test
        void archived_emptyRecipients_throwsLeagueArchived() {
            SendInvitationsRequest request =
                    new SendInvitationsRequest(OwnerType.LEAGUE, 10L, List.of(), MembershipRole.MEMBER);
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(LeagueArchivedException.class);
        }

        @Test
        void archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE, 10L, List.of(new InvitationRecipient(42L, null)), MembershipRole.MEMBER);
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.SEND));

            assertThatThrownBy(() -> service.sendInvitations(request, principal(SENDER_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
        }

        @Test
        void send_success_gateBeforePriorLookupBeforeSave() {
            SendInvitationsRequest request = new SendInvitationsRequest(
                    OwnerType.LEAGUE, 10L, List.of(new InvitationRecipient(42L, null)), MembershipRole.MEMBER);

            service.sendInvitations(request, principal(SENDER_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate, invitationRepository);
            order.verify(permissionContext).assertOwnerAdmin(any(), any(), any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            order.verify(invitationRepository)
                    .findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(
                            OwnerType.LEAGUE, 10L, 42L, InvitationStatus.SENT);
            order.verify(invitationRepository).save(any(Invitation.class));
        }

        /** A SENT invitation from league 10 to user 42, stubbed as the prior invitation a send to that user finds. */
        private Invitation priorSentInvitation() {
            Invitation prior = new Invitation();
            prior.setId(99L);
            prior.setStatus(InvitationStatus.SENT);
            prior.setOwnerType(OwnerType.LEAGUE);
            prior.setOwnerId(10L);
            prior.setInviteeUserId(42L);
            when(invitationRepository.findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(
                            eq(OwnerType.LEAGUE), eq(10L), eq(42L), eq(InvitationStatus.SENT)))
                    .thenReturn(Optional.of(prior));
            return prior;
        }
    }

    // =========================================================================
    // resendInvitation
    // =========================================================================

    @Nested
    class ResendInvitation {

        @Test
        void sentInvitation_extendsExpiry() {
            Invitation inv = activeInvitation(5L);
            Instant oldExpiry = inv.getExpiresAt();
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            Invitation updated = service.resendInvitation(5L, principal(SENDER_ID));

            assertThat(updated.getExpiresAt()).isAfter(oldExpiry);
            verify(rateLimiter).tryConsumeOrThrow("resendInvitation:5", 1);
            // Resend is a reminder, not a new invitation — no second #1 row.
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void acceptedInvitation_throwsAlreadyResponded() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.ACCEPTED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            assertThatThrownBy(() -> service.resendInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationAlreadyRespondedException.class);
        }

        @Test
        void expiredInvitation_throwsExpired() {
            Invitation inv = activeInvitation(5L);
            inv.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            assertThatThrownBy(() -> service.resendInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationExpiredException.class);
        }

        @Test
        void notFound_throwsNotFound() {
            when(invitationRepository.findById(5L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.resendInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationNotFoundException.class);
        }

        @Test
        void unreadableOwner_throwsNotFoundBeforeTheSendCheck() {
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(activeInvitation(5L)));
            doThrow(new InvitationNotFoundException(5L))
                    .when(ownerReadGate)
                    .requireReadable(eq(OwnerType.LEAGUE), eq(10L), any(), any());

            assertThatThrownBy(() -> service.resendInvitation(5L, principal(INVITEE_ID)))
                    .isInstanceOf(InvitationNotFoundException.class);
            verify(permissionContext, never())
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.SEND));
        }

        @Test
        void acceptedInvitation_nonAdmin_throwsRoleErrorBeforeLifecycle() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.ACCEPTED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.SEND));

            assertThatThrownBy(() -> service.resendInvitation(5L, principal(INVITEE_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verifyNoInteractions(entityManager);
        }

        /** Revoked after the first read: the re-read answers it, before the rate limit and with no write. */
        @Test
        void revokedBeforeTheLock_throwsAlreadyResponded_noRateLimitNoSave() {
            Invitation inv = activeInvitation(5L);
            Instant expiresAt = inv.getExpiresAt();
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            reReadAs(inv, InvitationStatus.REVOKED);

            assertThatThrownBy(() -> service.resendInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOfSatisfying(
                            InvitationAlreadyRespondedException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(InvitationStatus.REVOKED));
            assertThat(inv.getExpiresAt()).isEqualTo(expiresAt);
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
            verify(invitationRepository, never()).save(any());
        }

        @Test
        void archived_revokedInvitation_throwsLeagueArchived_beforeLifecycle_noSave() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.REVOKED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() -> service.resendInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(LeagueArchivedException.class);
            verify(invitationRepository, never()).save(any());
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
        }

        @Test
        void resend_success_gateBeforeSave() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            service.resendInvitation(5L, principal(SENDER_ID));

            InOrder order =
                    inOrder(permissionContext, ownerArchiveGate, entityManager, rateLimiter, invitationRepository);
            order.verify(permissionContext).assertOwnerAdmin(any(), any(), any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            order.verify(entityManager).refresh(inv, LockModeType.PESSIMISTIC_WRITE);
            order.verify(rateLimiter).tryConsumeOrThrow("resendInvitation:5", 1);
            order.verify(invitationRepository).save(inv);
        }
    }

    // =========================================================================
    // revokeInvitation
    // =========================================================================

    @Nested
    class RevokeInvitation {

        @Test
        void sentInvitation_transitionsToRevoked() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            Invitation updated = service.revokeInvitation(5L, principal(SENDER_ID));

            assertThat(updated.getStatus()).isEqualTo(InvitationStatus.REVOKED);
            InOrder order = inOrder(permissionContext, entityManager, invitationRepository);
            order.verify(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.REVOKE));
            order.verify(entityManager).refresh(inv, LockModeType.PESSIMISTIC_WRITE);
            order.verify(invitationRepository).save(inv);
        }

        /** Accepted after the first read: the re-read answers it, and the accept is not overwritten. */
        @Test
        void acceptedBeforeTheLock_throwsAlreadyResponded_noSave() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            reReadAs(inv, InvitationStatus.ACCEPTED);

            assertThatThrownBy(() -> service.revokeInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOfSatisfying(
                            InvitationAlreadyRespondedException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(InvitationStatus.ACCEPTED));
            verify(invitationRepository, never()).save(any());
        }

        @Test
        void acceptedInvitation_cannotBeRevoked() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.ACCEPTED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            assertThatThrownBy(() -> service.revokeInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationAlreadyRespondedException.class);
        }

        @Test
        void declinedInvitation_cannotBeRevoked() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.DECLINED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            assertThatThrownBy(() -> service.revokeInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationAlreadyRespondedException.class);
        }

        @Test
        void cerbosDenies_throwsInsufficientLeagueRole() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.REVOKE));

            assertThatThrownBy(() -> service.revokeInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
            verify(invitationRepository, never()).save(any());
            verifyNoInteractions(entityManager);
        }

        @Test
        void unreadableInvitation_throwsNotFound() {
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(activeInvitation(5L)));
            doThrow(new InvitationNotFoundException(5L)).when(permissionContext).requireReadable(any(), any(), any());

            assertThatThrownBy(() -> service.revokeInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationNotFoundException.class);
            verify(permissionContext, never()).assertOwnerAdmin(any(), any(), any(), any(), any());
        }
    }

    // =========================================================================
    // acceptInvitation
    // =========================================================================

    @Nested
    class AcceptInvitation {

        @Test
        void leagueInvitation_callsMembershipAndPlayerFacades() {
            Invitation inv = activeInvitation(5L);
            inv.setOwnerType(OwnerType.LEAGUE);
            inv.setOwnerId(10L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            Invitation updated = service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID));

            assertThat(updated.getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
            assertThat(updated.getAcceptedByUserId()).isEqualTo(42L);
            verify(leagueMembershipFacade).createOrReactivate(eq(10L), eq(42L), any(), anyLong());
            verify(leaguePlayerFacade).createOrReactivate(eq(10L), eq(42L), any());
            verify(groupMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verify(eventPublisher).publishEvent(new InvitationAcceptedEvent(5L, OwnerType.LEAGUE, 10L, 1L, 42L));
        }

        @Test
        void groupInvitation_callsGroupMembershipOnly() {
            Invitation inv = activeInvitation(5L);
            inv.setOwnerType(OwnerType.GROUP);
            inv.setOwnerId(11L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID));

            verify(groupMembershipFacade).createOrReactivate(eq(11L), eq(42L), any(), anyLong());
            verify(leagueMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verify(leaguePlayerFacade, never()).createOrReactivate(anyLong(), anyLong(), any());
        }

        @Test
        void tokenPath_lookupByTokenWithoutReadCheck() {
            Invitation inv = activeInvitation(5L);
            inv.setToken("tok-abc");
            when(invitationRepository.findByToken("tok-abc")).thenReturn(Optional.of(inv));

            Invitation updated =
                    service.acceptInvitation(new AcceptInvitationRequest(null, "tok-abc"), principal(INVITEE_ID));

            assertThat(updated.getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
            verify(permissionContext, never()).requireReadable(any(), any(), any());
        }

        @Test
        void tokenPath_answeredInvitation_foreignUser_throwsRecipientMismatch() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.ACCEPTED);
            when(invitationRepository.findByToken("tok-used")).thenReturn(Optional.of(inv));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ACCEPT));

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(null, "tok-used"), principal(7L)))
                    .isInstanceOf(InvitationRecipientMismatchException.class);
        }

        @Test
        void expiredInvitation_throwsExpired() {
            Invitation inv = activeInvitation(5L);
            inv.setExpiresAt(Instant.now().minus(1, ChronoUnit.HOURS));
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOf(InvitationExpiredException.class);
        }

        @Test
        void cerbosDenies_throwsRecipientMismatch() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ACCEPT));

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOf(InvitationRecipientMismatchException.class);
            verify(invitationRepository, never()).save(any());
            verifyNoInteractions(entityManager);
        }

        /**
         * Revoked, or accepted by the same invitee's other request, after the first read: the re-read answers it
         * before the membership step, with no write and no event.
         */
        @Test
        void answeredBeforeTheLock_throwsAlreadyResponded_noMembershipSaveOrEvent() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            reReadAs(inv, InvitationStatus.REVOKED);

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOfSatisfying(
                            InvitationAlreadyRespondedException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(InvitationStatus.REVOKED));
            verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            verify(leagueMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verify(leaguePlayerFacade, never()).createOrReactivate(anyLong(), anyLong(), any());
            verify(invitationRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_recipient_sent_throwsLeagueArchived_beforeLifecycle() {
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(activeInvitation(5L)));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOf(LeagueArchivedException.class);
            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ACCEPT));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            verify(leagueMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verify(leaguePlayerFacade, never()).createOrReactivate(anyLong(), anyLong(), any());
            verify(invitationRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
            verifyNoInteractions(entityManager);
        }

        /** The archive revoked it: its recipient is told the owner is archived, not that it was revoked. */
        @Test
        void archived_recipient_revokedUnexpired_throwsLeagueArchived() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.REVOKED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOf(LeagueArchivedException.class);
            verify(invitationRepository, never()).save(any());
        }

        /** Guard: an expired invitation keeps today's answer and takes no owner lock. */
        @Test
        void archived_recipient_expired_throwsExpired_gateNeverCalled() {
            Invitation inv = activeInvitation(5L);
            inv.setExpiresAt(Instant.now().minus(1, ChronoUnit.HOURS));
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOf(InvitationExpiredException.class);
            verifyNoInteractions(ownerArchiveGate);
        }

        /**
         * A first read that skips the gate is answered from that read, without the row lock: a resend committing
         * meanwhile must not let the accept take the invitation lock and then, in the membership step, the owner lock.
         */
        @Test
        void expiredFirstRead_resendCommittedMeanwhile_throwsExpired_noLockGateOrMembership() {
            Invitation inv = activeInvitation(5L);
            inv.setExpiresAt(Instant.now().minus(1, ChronoUnit.SECONDS));
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            // What a locked re-read would find after the resend: a later expiry.
            reReadAfter(inv, row -> row.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS)));

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOf(InvitationExpiredException.class);
            verifyNoInteractions(entityManager, ownerArchiveGate, leagueMembershipFacade, leaguePlayerFacade);
            verify(invitationRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        /** Guard: only SENT and REVOKED reach the gate, so a declined invitation keeps today's answer. */
        @Test
        void archived_recipient_declined_throwsAlreadyRespondedDeclined_gateNeverCalled() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.DECLINED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() ->
                            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID)))
                    .isInstanceOfSatisfying(
                            InvitationAlreadyRespondedException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(InvitationStatus.DECLINED));
            verifyNoInteractions(ownerArchiveGate);
        }

        /** Guard: anyone but the recipient learns nothing about the owner. */
        @Test
        void archived_nonRecipient_throwsMismatch_gateNeverCalled() {
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(activeInvitation(5L)));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.ACCEPT));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() -> service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(7L)))
                    .isInstanceOf(InvitationRecipientMismatchException.class);
            verifyNoInteractions(ownerArchiveGate);
        }

        /**
         * The owner share lock comes before the invitation row lock, and both before any membership write and the
         * invitation save.
         */
        @Test
        void accept_success_gateBeforeLockBeforeFacadeBeforeSave() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            service.acceptInvitation(new AcceptInvitationRequest(5L, null), principal(INVITEE_ID));

            InOrder order = inOrder(
                    permissionContext, ownerArchiveGate, entityManager, leagueMembershipFacade, invitationRepository);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.ACCEPT));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            order.verify(entityManager).refresh(inv, LockModeType.PESSIMISTIC_WRITE);
            order.verify(leagueMembershipFacade).createOrReactivate(eq(10L), eq(INVITEE_ID), any(), anyLong());
            order.verify(invitationRepository).save(inv);
        }
    }

    // =========================================================================
    // declineInvitation
    // =========================================================================

    @Nested
    class DeclineInvitation {

        @Test
        void sentInvitation_transitionsToDeclined() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            Invitation updated = service.declineInvitation(5L, principal(INVITEE_ID));

            assertThat(updated.getStatus()).isEqualTo(InvitationStatus.DECLINED);
            verify(eventPublisher).publishEvent(new InvitationDeclinedEvent(5L, OwnerType.LEAGUE, 10L, 1L, 42L));
            InOrder order = inOrder(permissionContext, entityManager, invitationRepository);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.DECLINE));
            order.verify(entityManager).refresh(inv, LockModeType.PESSIMISTIC_WRITE);
            order.verify(invitationRepository).save(inv);
        }

        /** Accepted by the invitee's other tab after the first read: the re-read answers it, with no write or event. */
        @Test
        void acceptedBeforeTheLock_throwsAlreadyResponded_noSaveOrEvent() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            reReadAs(inv, InvitationStatus.ACCEPTED);

            assertThatThrownBy(() -> service.declineInvitation(5L, principal(INVITEE_ID)))
                    .isInstanceOfSatisfying(
                            InvitationAlreadyRespondedException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(InvitationStatus.ACCEPTED));
            verify(invitationRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        /** The locked re-read's expiry decides, not the first read's: now expired, so no write or event. */
        @Test
        void reReadShowsExpired_throwsExpired_noSaveOrEvent() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            reReadAfter(inv, row -> row.setExpiresAt(Instant.now().minus(1, ChronoUnit.SECONDS)));

            assertThatThrownBy(() -> service.declineInvitation(5L, principal(INVITEE_ID)))
                    .isInstanceOf(InvitationExpiredException.class);
            verify(invitationRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void acceptedInvitation_cannotBeDeclined() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.ACCEPTED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));

            assertThatThrownBy(() -> service.declineInvitation(5L, principal(INVITEE_ID)))
                    .isInstanceOf(InvitationAlreadyRespondedException.class);
        }

        @Test
        void notInvitee_throwsRecipientMismatchBeforeLifecycle() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.ACCEPTED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.DECLINE));

            assertThatThrownBy(() -> service.declineInvitation(5L, principal(SENDER_ID)))
                    .isInstanceOf(InvitationRecipientMismatchException.class);
            verify(invitationRepository, never()).save(any());
            verifyNoInteractions(entityManager);
        }

        /** Guard: declining an invitation the archive revoked answers REVOKED, with no owner lock. */
        @Test
        void archiveRevokedInvitation_throwsAlreadyRespondedRevoked_gateNeverCalled() {
            Invitation inv = activeInvitation(5L);
            inv.setStatus(InvitationStatus.REVOKED);
            when(invitationRepository.findById(5L)).thenReturn(Optional.of(inv));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            assertThatThrownBy(() -> service.declineInvitation(5L, principal(INVITEE_ID)))
                    .isInstanceOfSatisfying(
                            InvitationAlreadyRespondedException.class,
                            e -> assertThat(e.getCurrentStatus()).isEqualTo(InvitationStatus.REVOKED));
            verifyNoInteractions(ownerArchiveGate);
        }
    }

    // =========================================================================
    // resolveInvite
    // =========================================================================

    @Nested
    class ResolveInvite {

        @Test
        void unknownToken_returnsEmpty() {
            when(invitationRepository.findByTokenAndStatus("x", InvitationStatus.SENT))
                    .thenReturn(Optional.empty());
            when(inviteLinkRepository.findByToken("x")).thenReturn(Optional.empty());

            assertThat(service.resolveInvite("x")).isEmpty();
        }

        @Test
        void blankToken_returnsEmpty() {
            assertThat(service.resolveInvite("")).isEmpty();
            assertThat(service.resolveInvite(null)).isEmpty();
        }

        @Test
        void sentInvitationToken_returnsPreview() {
            Invitation inv = activeInvitation(5L);
            inv.setOwnerType(OwnerType.LEAGUE);
            inv.setOwnerId(10L);
            when(invitationRepository.findByTokenAndStatus("tok", InvitationStatus.SENT))
                    .thenReturn(Optional.of(inv));
            League league = new League();
            league.setName("Test League");
            league.setVisibility(LeagueVisibility.PUBLIC);
            when(leagueRepository.findById(10L)).thenReturn(Optional.of(league));
            when(leagueMembershipRepository.countByLeagueIdAndDepartedAtIsNull(10L))
                    .thenReturn(3L);

            var preview = service.resolveInvite("tok");

            assertThat(preview).isPresent();
            assertThat(preview.get().ownerType()).isEqualTo(OwnerType.LEAGUE);
            assertThat(preview.get().ownerId()).isEqualTo(10L);
            assertThat(preview.get().ownerName()).isEqualTo("Test League");
            assertThat(preview.get().memberCount()).isEqualTo(3);
            assertThat(preview.get().status()).isEqualTo(InvitationStatus.SENT);
            assertThat(preview.get().kind()).isEqualTo(InviteTokenKind.INVITATION);
        }

        private void stubLink(InviteLink link) {
            when(invitationRepository.findByTokenAndStatus("lnk", InvitationStatus.SENT))
                    .thenReturn(Optional.empty());
            when(inviteLinkRepository.findByToken("lnk")).thenReturn(Optional.of(link));
        }

        private InviteLink link() {
            InviteLink link = new InviteLink();
            link.setOwnerType(OwnerType.LEAGUE);
            link.setOwnerId(10L);
            link.setCreatedById(5L);
            link.setToken("lnk");
            return link;
        }

        @Test
        void exhaustedLink_returnsEmpty() {
            InviteLink link = link();
            link.setUsesRemaining(0);
            stubLink(link);

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        @Test
        void revokedLink_returnsEmpty() {
            InviteLink link = link();
            link.setRevokedAt(Instant.now());
            link.setRevokedById(9L);
            stubLink(link);

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        private League archivedLeague() {
            League league = new League();
            league.setName("Old League");
            league.setVisibility(LeagueVisibility.PUBLIC);
            league.setStatus(LeagueStatus.ARCHIVED);
            when(leagueRepository.findById(10L)).thenReturn(Optional.of(league));
            return league;
        }

        private InviteLink archiveRevokedGroupLink() {
            InviteLink link = link();
            link.setOwnerType(OwnerType.GROUP);
            link.setRevokedAt(Instant.now());
            return link;
        }

        @Test
        void archiveRevokedLink_archivedLeague_returnsFlaggedPreview() {
            InviteLink link = link();
            link.setRevokedAt(Instant.now());
            stubLink(link);
            archivedLeague();

            var preview = service.resolveInvite("lnk").orElseThrow();

            assertThat(preview.ownerArchived()).isTrue();
            assertThat(preview.status()).isEqualTo(InvitationStatus.REVOKED);
            assertThat(preview.kind()).isEqualTo(InviteTokenKind.INVITE_LINK);
            assertThat(preview.ownerName()).isEqualTo("Old League");
        }

        @Test
        void activeLink_archivedGroup_returnsFlaggedPreview() {
            InviteLink link = link();
            link.setOwnerType(OwnerType.GROUP);
            stubLink(link);
            Group group = new Group();
            group.setName("Old Group");
            group.setStatus(GroupStatus.ARCHIVED);
            when(groupRepository.findById(10L)).thenReturn(Optional.of(group));

            var preview = service.resolveInvite("lnk").orElseThrow();

            assertThat(preview.ownerArchived()).isTrue();
            assertThat(preview.status()).isEqualTo(InvitationStatus.REVOKED);
        }

        @Test
        void adminRevokedLink_archivedLeague_isEmpty() {
            InviteLink link = link();
            link.setRevokedAt(Instant.now());
            link.setRevokedById(9L);
            stubLink(link);
            archivedLeague();

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        @Test
        void exhaustedLink_archivedGroup_isEmpty() {
            InviteLink link = link();
            link.setOwnerType(OwnerType.GROUP);
            link.setUsesRemaining(0);
            stubLink(link);
            Group group = new Group();
            group.setName("Old Group");
            group.setStatus(GroupStatus.ARCHIVED);
            when(groupRepository.findById(10L)).thenReturn(Optional.of(group));

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        /** A used-up link on an archived owner is empty, not a flagged preview. */
        @Test
        void exhaustedArchiveRevokedLink_archivedLeague_isEmpty() {
            InviteLink link = link();
            link.setRevokedAt(Instant.now());
            link.setUsesRemaining(0);
            stubLink(link);
            archivedLeague();

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        @Test
        void expiredSentInvitationToken_archivedLeague_isEmpty() {
            Invitation inv = activeInvitation(5L);
            inv.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
            when(invitationRepository.findByTokenAndStatus("tok", InvitationStatus.SENT))
                    .thenReturn(Optional.of(inv));
            archivedLeague();

            assertThat(service.resolveInvite("tok")).isEmpty();
        }

        @Test
        void expiredNonRevokedLink_archivedLeague_isEmpty() {
            InviteLink link = link();
            link.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
            stubLink(link);
            archivedLeague();

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        /** Catches the archived branch moving above the expiry check. */
        @Test
        void resolveInvite_archiveRevokedLink_pastExpiry_isNull() {
            InviteLink link = archiveRevokedGroupLink();
            link.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
            stubLink(link);
            Group group = new Group();
            group.setStatus(GroupStatus.ARCHIVED);
            when(groupRepository.findById(10L)).thenReturn(Optional.of(group));

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        /** Guard: nothing archived, nothing flagged; the status is still SENT. */
        @Test
        void activeLink_activeLeague_ownerArchivedFalse_statusSent() {
            InviteLink link = link();
            stubLink(link);
            League league = new League();
            league.setName("Test League");
            league.setVisibility(LeagueVisibility.PUBLIC);
            league.setStatus(LeagueStatus.ACTIVE);
            when(leagueRepository.findById(10L)).thenReturn(Optional.of(league));

            var preview = service.resolveInvite("lnk").orElseThrow();

            assertThat(preview.ownerArchived()).isFalse();
            assertThat(preview.status()).isEqualTo(InvitationStatus.SENT);
        }

        /** Guard: a revoked invitation token is not looked up at all, whatever its owner's state. */
        @Test
        void revokedInvitationToken_archivedLeague_isEmpty() {
            when(invitationRepository.findByTokenAndStatus("tok", InvitationStatus.SENT))
                    .thenReturn(Optional.empty());
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.empty());
            archivedLeague();

            assertThat(service.resolveInvite("tok")).isEmpty();
        }

        @Test
        void sentInvitationToken_archivedLeague_returnsFlaggedPreview() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findByTokenAndStatus("tok", InvitationStatus.SENT))
                    .thenReturn(Optional.of(inv));
            archivedLeague();

            var preview = service.resolveInvite("tok").orElseThrow();

            assertThat(preview.ownerArchived()).isTrue();
            assertThat(preview.status()).isEqualTo(InvitationStatus.REVOKED);
            assertThat(preview.kind()).isEqualTo(InviteTokenKind.INVITATION);
        }

        /** Defensive: a link revoked by archive whose owner is not archived (data drift) stays null. */
        @Test
        void archiveRevokedLink_activeLeague_isEmpty() {
            InviteLink link = link();
            link.setRevokedAt(Instant.now());
            stubLink(link);
            League league = new League();
            league.setVisibility(LeagueVisibility.PUBLIC);
            league.setStatus(LeagueStatus.ACTIVE);
            when(leagueRepository.findById(10L)).thenReturn(Optional.of(league));

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        @Test
        void expiredLink_returnsEmpty() {
            InviteLink link = link();
            link.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
            stubLink(link);

            assertThat(service.resolveInvite("lnk")).isEmpty();
        }

        @Test
        void activeLink_returnsInviteLinkPreviewWithSentStatus() {
            InviteLink link = link();
            link.setUsesRemaining(2);
            stubLink(link);
            League league = new League();
            league.setName("Test League");
            league.setVisibility(LeagueVisibility.PUBLIC);
            when(leagueRepository.findById(10L)).thenReturn(Optional.of(league));
            when(leagueMembershipRepository.countByLeagueIdAndDepartedAtIsNull(10L))
                    .thenReturn(3L);

            var preview = service.resolveInvite("lnk").orElseThrow();

            assertThat(preview.kind()).isEqualTo(InviteTokenKind.INVITE_LINK);
            assertThat(preview.status()).isEqualTo(InvitationStatus.SENT);
            assertThat(preview.usesRemaining()).isEqualTo(2);
        }

        @Test
        void unlistedLeague_coarsensMemberCount() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findByTokenAndStatus("tok", InvitationStatus.SENT))
                    .thenReturn(Optional.of(inv));
            League league = new League();
            league.setVisibility(LeagueVisibility.UNLISTED);
            when(leagueRepository.findById(10L)).thenReturn(Optional.of(league));
            when(leagueMembershipRepository.countByLeagueIdAndDepartedAtIsNull(10L))
                    .thenReturn(13L);

            assertThat(service.resolveInvite("tok").orElseThrow().memberCount()).isEqualTo(10);
        }

        @Test
        void missingOwner_returnsEmpty() {
            Invitation inv = activeInvitation(5L);
            when(invitationRepository.findByTokenAndStatus("tok", InvitationStatus.SENT))
                    .thenReturn(Optional.of(inv));
            when(leagueRepository.findById(10L)).thenReturn(Optional.empty());

            assertThat(service.resolveInvite("tok")).isEmpty();
        }

        @Test
        void coarsenMemberCount_floorsToFiveWithMinimumFive() {
            assertThat(InvitationServiceImpl.coarsenMemberCount(0)).isEqualTo(5);
            assertThat(InvitationServiceImpl.coarsenMemberCount(4)).isEqualTo(5);
            assertThat(InvitationServiceImpl.coarsenMemberCount(7)).isEqualTo(5);
            assertThat(InvitationServiceImpl.coarsenMemberCount(10)).isEqualTo(10);
            assertThat(InvitationServiceImpl.coarsenMemberCount(14)).isEqualTo(10);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Invitation activeInvitation(Long id) {
        Invitation inv = new Invitation();
        inv.setId(id);
        inv.setOwnerType(OwnerType.LEAGUE);
        inv.setOwnerId(10L);
        inv.setInvitedById(1L);
        inv.setInviteeUserId(INVITEE_ID);
        inv.setRole(MembershipRole.MEMBER);
        inv.setStatus(InvitationStatus.SENT);
        inv.setToken("token-" + id);
        inv.setExpiresAt(Instant.now().plus(7, ChronoUnit.DAYS));
        inv.setSentAt(Instant.now().minus(1, ChronoUnit.HOURS));
        inv.setLastEventAt(inv.getSentAt());
        return inv;
    }
}
