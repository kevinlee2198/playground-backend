package com.wilton.playground.league.shared.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InviteLinkExhaustedException;
import com.wilton.playground.league.exception.InviteLinkExpiredException;
import com.wilton.playground.league.exception.InviteLinkNotFoundException;
import com.wilton.playground.league.exception.InviteLinkRevokedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.api.GroupMembershipFacade;
import com.wilton.playground.league.shared.api.LeagueMembershipFacade;
import com.wilton.playground.league.shared.api.LeaguePlayerFacade;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.event.InviteLinkRedeemedEvent;
import com.wilton.playground.league.shared.repository.InviteLinkRedemptionRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.InvitationOwnerReadGate;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class InviteLinkServiceImplTest {

    private static final Long CREATOR_ID = 1L;
    private static final Long REDEEMER_ID = 42L;

    @Mock
    private EntityManager entityManager;

    @Mock
    private InviteLinkRepository inviteLinkRepository;

    @Mock
    private InviteLinkRedemptionRepository inviteLinkRedemptionRepository;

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
    private LeagueMembershipRepository leagueMembershipRepository;

    @Mock
    private GroupMembershipRepository groupMembershipRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private PlaygroundUserService playgroundUserService;

    private InviteLinkServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new InviteLinkServiceImpl(
                entityManager,
                inviteLinkRepository,
                inviteLinkRedemptionRepository,
                rateLimiter,
                leagueMembershipFacade,
                groupMembershipFacade,
                leaguePlayerFacade,
                permissionContext,
                ownerReadGate,
                ownerArchiveGate,
                leagueMembershipRepository,
                groupMembershipRepository,
                eventPublisher,
                playgroundUserService);
        doNothing().when(ownerReadGate).requireReadable(any(), any(), any(), any());
        doNothing().when(permissionContext).assertOwnerAdmin(any(), any(), any(), any(), any());
        when(inviteLinkRepository.save(any(InviteLink.class))).thenAnswer(inv -> inv.getArgument(0));
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
        when(inviteLinkRedemptionRepository.insertIfAbsent(anyLong(), anyLong(), any()))
                .thenReturn(1);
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

    // =========================================================================
    // createInviteLink
    // =========================================================================

    @Nested
    class Create {

        @Test
        void persistsWithMemberRoleAndUsesRemaining() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null);

            CreateInviteLinkResult result = service.createInviteLink(request, principal(CREATOR_ID));

            InviteLink link = result.inviteLink();
            assertThat(link.getOwnerType()).isEqualTo(OwnerType.LEAGUE);
            assertThat(link.getOwnerId()).isEqualTo(10L);
            assertThat(link.getCreatedById()).isEqualTo(CREATOR_ID);
            assertThat(link.getRole()).isEqualTo(MembershipRole.MEMBER);
            assertThat(link.getMaxUses()).isEqualTo(5);
            assertThat(link.getUsesRemaining()).isEqualTo(5);
            assertThat(result.plaintextToken()).isEqualTo(link.getToken());
        }

        @Test
        void zeroMaxUses_throwsInvalidInput() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 0, null);
            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOfSatisfying(InvalidInputException.class, e -> {
                        assertThat(e.getField()).isEqualTo("maxUses");
                        assertThat(e.getCode()).isEqualTo("MUST_BE_POSITIVE");
                    });
        }

        @Test
        void pastExpiry_throwsInvalidInput() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(
                    OwnerType.LEAGUE, 10L, null, Instant.now().minus(1, ChronoUnit.HOURS));
            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOfSatisfying(InvalidInputException.class, e -> {
                        assertThat(e.getField()).isEqualTo("expiresAt");
                        assertThat(e.getCode()).isEqualTo("MUST_BE_FUTURE");
                    });
        }

        @Test
        void invalidInputFromNonAdmin_reportsRoleErrorNotValidation() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 0, null);
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.CREATE));

            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
        }

        @Test
        void unreadableOwner_throwsOwnerNotFoundBeforeAnyActionCheck() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null);
            doThrow(new InvitationOwnerNotFoundException(OwnerType.LEAGUE, 10L))
                    .when(ownerReadGate)
                    .requireReadable(eq(OwnerType.LEAGUE), eq(10L), any(), any());

            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOf(InvitationOwnerNotFoundException.class);
            verify(permissionContext, never()).assertOwnerAdmin(any(), any(), any(), any(), any());
            verify(inviteLinkRepository, never()).save(any());
        }

        @Test
        void cerbosDeniesOnLeague_throwsInsufficientLeagueRole() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null);
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.CREATE));

            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
            verify(inviteLinkRepository, never()).save(any());
        }

        @Test
        void cerbosDeniesOnGroup_throwsInsufficientGroupRole() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.GROUP, 11L, 5, null);
            doThrow(new InsufficientGroupRoleException(11L, "GROUP_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.CREATE));

            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(inviteLinkRepository, never()).save(any());
        }

        @Test
        void archived_admin_throwsGroupArchived_beforeValidation() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.GROUP, 11L, 0, null);
            doThrow(new GroupArchivedException(11L)).when(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);

            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOf(GroupArchivedException.class);
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
            verify(inviteLinkRepository, never()).save(any());
        }

        @Test
        void archived_nonAdmin_throwsInsufficientRole_gateNeverCalled() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.GROUP, 11L, 5, null);
            doThrow(new InsufficientGroupRoleException(11L, "GROUP_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.CREATE));

            assertThatThrownBy(() -> service.createInviteLink(request, principal(CREATOR_ID)))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
        }

        @Test
        void create_success_gateAfterAdminCheckBeforeSave() {
            CreateInviteLinkRequest request = new CreateInviteLinkRequest(OwnerType.LEAGUE, 10L, 5, null);

            service.createInviteLink(request, principal(CREATOR_ID));

            InOrder order = inOrder(permissionContext, ownerArchiveGate, inviteLinkRepository);
            order.verify(permissionContext).assertOwnerAdmin(any(), any(), any(), any(), any());
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            order.verify(inviteLinkRepository).save(any(InviteLink.class));
        }
    }

    // =========================================================================
    // revokeInviteLink
    // =========================================================================

    @Nested
    class Revoke {

        @Test
        void setsRevokedAtAndBy() {
            InviteLink link = activeLink(5L);
            when(inviteLinkRepository.findById(5L)).thenReturn(Optional.of(link));

            InviteLink updated = service.revokeInviteLink(5L, principal(7L));

            assertThat(updated.getRevokedAt()).isNotNull();
            assertThat(updated.getRevokedById()).isEqualTo(7L);
        }

        @Test
        void alreadyRevoked_isIdempotent() {
            InviteLink link = activeLink(5L);
            Instant original = Instant.now().minus(1, ChronoUnit.DAYS);
            link.setRevokedAt(original);
            link.setRevokedById(9L);
            when(inviteLinkRepository.findById(5L)).thenReturn(Optional.of(link));

            InviteLink updated = service.revokeInviteLink(5L, principal(7L));

            assertThat(updated.getRevokedAt()).isEqualTo(original);
            assertThat(updated.getRevokedById()).isEqualTo(9L);
        }

        @Test
        void notFound_throwsNotFound() {
            when(inviteLinkRepository.findById(5L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.revokeInviteLink(5L, principal(7L)))
                    .isInstanceOf(InviteLinkNotFoundException.class);
        }

        @Test
        void cerbosDenies_throwsInsufficientLeagueRole() {
            InviteLink link = activeLink(5L);
            when(inviteLinkRepository.findById(5L)).thenReturn(Optional.of(link));
            doThrow(new InsufficientLeagueRoleException(10L, "LEAGUE_ADMIN"))
                    .when(permissionContext)
                    .assertOwnerAdmin(any(), any(), any(), any(), eq(PlaygroundResourceAction.REVOKE));

            assertThatThrownBy(() -> service.revokeInviteLink(5L, principal(7L)))
                    .isInstanceOf(InsufficientLeagueRoleException.class);
            verify(inviteLinkRepository, never()).save(any());
        }

        @Test
        void unreadableLink_throwsNotFoundBeforeRevokeCheck() {
            InviteLink link = activeLink(5L);
            when(inviteLinkRepository.findById(5L)).thenReturn(Optional.of(link));
            doThrow(InviteLinkNotFoundException.byId(5L))
                    .when(permissionContext)
                    .requireReadable(any(), any(), any());

            assertThatThrownBy(() -> service.revokeInviteLink(5L, principal(7L)))
                    .isInstanceOf(InviteLinkNotFoundException.class);
            verify(permissionContext, never()).assertOwnerAdmin(any(), any(), any(), any(), any());
            verify(inviteLinkRepository, never()).save(any());
        }
    }

    // =========================================================================
    // redeemInviteLink
    // =========================================================================

    @Nested
    class Redeem {

        @Test
        void happyPath_decrementsInsertsRedemptionAndCallsFacade() {
            InviteLink link = activeLink(5L);
            link.setOwnerType(OwnerType.LEAGUE);
            link.setOwnerId(10L);
            link.setMaxUses(3);
            link.setUsesRemaining(3);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(false);
            when(inviteLinkRepository.decrementUsesRemaining(5L)).thenReturn(1);
            // The refresh loads the row as the decrement left it, after a concurrent redeem: not the loaded 3 - 1.
            doAnswer(inv -> {
                        inv.<InviteLink>getArgument(0).setUsesRemaining(1);
                        return null;
                    })
                    .when(entityManager)
                    .refresh(link);
            PlaygroundUser redeemer = new PlaygroundUser();
            redeemer.setDisplayName("Redeemer");
            when(playgroundUserService.getUser(eq(REDEEMER_ID), any())).thenReturn(Optional.of(redeemer));

            RedeemInviteLinkResult result = service.redeemInviteLink("tok", principal(REDEEMER_ID));

            assertThat(result.alreadyMember()).isFalse();
            assertThat(result.inviteLink().getUsesRemaining()).isEqualTo(1);
            InOrder order = inOrder(inviteLinkRepository, entityManager);
            order.verify(inviteLinkRepository).decrementUsesRemaining(5L);
            order.verify(entityManager).refresh(link);
            verify(inviteLinkRedemptionRepository).insertIfAbsent(eq(5L), eq(REDEEMER_ID), any());
            verify(leagueMembershipFacade).createOrReactivate(eq(10L), eq(REDEEMER_ID), any(), anyLong());
            verify(leaguePlayerFacade).createOrReactivate(10L, REDEEMER_ID, "Redeemer");
            verify(eventPublisher)
                    .publishEvent(new InviteLinkRedeemedEvent(5L, OwnerType.LEAGUE, 10L, CREATOR_ID, REDEEMER_ID));
        }

        @Test
        void groupOwner_onlyCallsGroupFacade() {
            InviteLink link = activeLink(5L);
            link.setOwnerType(OwnerType.GROUP);
            link.setOwnerId(11L);
            link.setMaxUses(null);
            link.setUsesRemaining(null);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(false);

            service.redeemInviteLink("tok", principal(REDEEMER_ID));

            verify(groupMembershipFacade).createOrReactivate(eq(11L), eq(REDEEMER_ID), any(), anyLong());
            verify(leagueMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verify(leaguePlayerFacade, never()).createOrReactivate(anyLong(), anyLong(), any());
        }

        @Test
        void unlimitedLink_skipsDecrement() {
            InviteLink link = activeLink(5L);
            link.setMaxUses(null);
            link.setUsesRemaining(null);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(false);

            service.redeemInviteLink("tok", principal(REDEEMER_ID));

            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(entityManager, never()).refresh(any());
        }

        @Test
        void alreadyRedeemed_isNoOp() {
            InviteLink link = activeLink(5L);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(true);

            RedeemInviteLinkResult result = service.redeemInviteLink("tok", principal(REDEEMER_ID));

            assertThat(result.alreadyMember()).isTrue();
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
            // Requirements Q4: a repeat visit is a silent success — no #4 for the issuer.
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void exhausted_throwsExhausted() {
            InviteLink link = activeLink(5L);
            link.setMaxUses(3);
            link.setUsesRemaining(1);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(false);
            when(inviteLinkRepository.decrementUsesRemaining(5L)).thenReturn(0);

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(InviteLinkExhaustedException.class);
            verify(entityManager, never()).refresh(any());
            // The claimed redemption row goes with the transaction's rollback.
            verify(leagueMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verifyNoInteractions(eventPublisher);
        }

        /**
         * The same user's overlapping request claimed the redemption first: this one uses nothing, and answers as the
         * member that request made the caller, with the link as that request left it.
         */
        @Test
        void claimConflict_returnsAlreadyMemberAsMember_noDecrementMembershipOrEvent() {
            InviteLink link = activeLink(5L);
            link.setMaxUses(3);
            link.setUsesRemaining(3);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.insertIfAbsent(eq(5L), eq(REDEEMER_ID), any()))
                    .thenReturn(0);
            // The other request's decrement, as the refresh reads it.
            doAnswer(inv -> {
                        inv.<InviteLink>getArgument(0).setUsesRemaining(2);
                        return null;
                    })
                    .when(entityManager)
                    .refresh(link);
            PlaygroundPrincipal redeemer = principal(REDEEMER_ID);
            // A role memoised as a non-member, as by the REDEEM check.
            redeemer.attributes().put("memoised-role", "none");

            RedeemInviteLinkResult result = service.redeemInviteLink("tok", redeemer);

            assertThat(result.alreadyMember()).isTrue();
            assertThat(result.inviteLink().getUsesRemaining()).isEqualTo(2);
            assertThat(redeemer.attributes()).isEmpty();
            verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(leagueMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verify(leaguePlayerFacade, never()).createOrReactivate(anyLong(), anyLong(), any());
            verifyNoInteractions(eventPublisher);
        }

        @Test
        void revoked_throwsRevoked() {
            InviteLink link = activeLink(5L);
            link.setRevokedAt(Instant.now());
            // An Admin's revoke sets both fields; revokedAt alone marks an archive revoke (tests below).
            link.setRevokedById(9L);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(InviteLinkRevokedException.class);
        }

        @Test
        void expired_throwsExpired() {
            InviteLink link = activeLink(5L);
            link.setExpiresAt(Instant.now().minus(1, ChronoUnit.HOURS));
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(InviteLinkExpiredException.class);
        }

        @Test
        void unknownToken_throwsNotFound() {
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(InviteLinkNotFoundException.class);
        }

        @Test
        void cerbosDenies_throwsAccessDenied() {
            InviteLink link = activeLink(5L);
            link.setMaxUses(3);
            link.setUsesRemaining(3);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(false);
            doThrow(new AccessDeniedException("nope"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.REDEEM));

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(AccessDeniedException.class);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
        }

        @Test
        void archiveRevokedLink_throwsGroupArchived_decrementNever() {
            InviteLink link = archiveRevokedGroupLink();
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            doThrow(new GroupArchivedException(11L)).when(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(GroupArchivedException.class);
            InOrder order = inOrder(permissionContext, ownerArchiveGate);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.REDEEM));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
            verify(groupMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
            verifyNoInteractions(eventPublisher);
        }

        /** Guard: an Admin's revoke keeps today's answer, archived or not, and never reaches the owner lock. */
        @Test
        void adminRevokedLink_archivedOwner_throwsRevoked_gateNeverCalled() {
            InviteLink link = archiveRevokedGroupLink();
            link.setRevokedById(9L);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            doThrow(new GroupArchivedException(11L)).when(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(InviteLinkRevokedException.class);
            verifyNoInteractions(ownerArchiveGate);
        }

        /** Defensive: the archive marker on an owner the gate passes is still a revoked link, never a redemption. */
        @Test
        void archiveRevokedLink_ownerNotArchived_throwsRevoked() {
            InviteLink link = archiveRevokedGroupLink();
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(InviteLinkRevokedException.class);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
            verify(groupMembershipFacade, never()).createOrReactivate(anyLong(), anyLong(), any(), anyLong());
        }

        /** The owner share lock comes before the redemption claim, and the claim before the decrement's row lock. */
        @Test
        void redeem_capped_success_gateBeforeClaimBeforeDecrement() {
            InviteLink link = activeLink(5L);
            link.setMaxUses(3);
            link.setUsesRemaining(3);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRepository.decrementUsesRemaining(5L)).thenReturn(1);

            service.redeemInviteLink("tok", principal(REDEEMER_ID));

            InOrder order = inOrder(
                    permissionContext,
                    ownerArchiveGate,
                    inviteLinkRepository,
                    inviteLinkRedemptionRepository,
                    leagueMembershipFacade);
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.REDEEM));
            order.verify(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);
            order.verify(inviteLinkRedemptionRepository).insertIfAbsent(eq(5L), eq(REDEEMER_ID), any());
            order.verify(inviteLinkRepository).decrementUsesRemaining(5L);
            order.verify(leagueMembershipFacade).createOrReactivate(eq(10L), eq(REDEEMER_ID), any(), anyLong());
        }

        /** Guard: a current member re-visiting the link is told so, archived or not, without the owner lock. */
        @Test
        void priorRedeemer_currentMember_returnsAlreadyMember_gateNeverCalled() {
            InviteLink link = activeLink(5L);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(true);
            when(leagueMembershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(10L, REDEEMER_ID))
                    .thenReturn(Optional.of(new LeagueMembership()));
            doThrow(new LeagueArchivedException(10L)).when(ownerArchiveGate).requireNotArchived(OwnerType.LEAGUE, 10L);

            RedeemInviteLinkResult result = service.redeemInviteLink("tok", principal(REDEEMER_ID));

            assertThat(result.alreadyMember()).isTrue();
            verifyNoInteractions(ownerArchiveGate);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
        }

        /** Someone who redeemed the link and then left is told the owner is archived. */
        @Test
        void priorRedeemer_formerMember_archivedOwner_throwsGroupArchived() {
            InviteLink link = activeLink(5L);
            link.setOwnerType(OwnerType.GROUP);
            link.setOwnerId(11L);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(true);
            when(groupMembershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(11L, REDEEMER_ID))
                    .thenReturn(Optional.empty());
            doThrow(new GroupArchivedException(11L)).when(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(GroupArchivedException.class);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
        }

        /** Guard: on an active owner a former member keeps the already-redeemed answer. */
        @Test
        void priorRedeemer_formerMember_activeOwner_returnsAlreadyMember() {
            InviteLink link = activeLink(5L);
            link.setOwnerType(OwnerType.GROUP);
            link.setOwnerId(11L);
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(true);
            when(groupMembershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(11L, REDEEMER_ID))
                    .thenReturn(Optional.empty());

            RedeemInviteLinkResult result = service.redeemInviteLink("tok", principal(REDEEMER_ID));

            assertThat(result.alreadyMember()).isTrue();
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
            verifyNoInteractions(eventPublisher);
        }

        /** GROUP branch of the member check: a current member re-visiting an archive-revoked link keeps its answer. */
        @Test
        void priorRedeemer_currentGroupMember_archiveRevokedLink_returnsAlreadyMember_gateNeverCalled() {
            InviteLink link = archiveRevokedGroupLink();
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(true);
            when(groupMembershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(11L, REDEEMER_ID))
                    .thenReturn(Optional.of(new GroupMembership()));
            doThrow(new GroupArchivedException(11L)).when(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);

            RedeemInviteLinkResult result = service.redeemInviteLink("tok", principal(REDEEMER_ID));

            assertThat(result.alreadyMember()).isTrue();
            verifyNoInteractions(ownerArchiveGate);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
        }

        /** GROUP branch of the member check: a former member re-using an archive-revoked link gets the archived answer. */
        @Test
        void priorRedeemer_formerGroupMember_archiveRevokedLink_throwsGroupArchived() {
            InviteLink link = archiveRevokedGroupLink();
            when(inviteLinkRepository.findByToken("tok")).thenReturn(Optional.of(link));
            when(inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(5L, REDEEMER_ID))
                    .thenReturn(true);
            when(groupMembershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(11L, REDEEMER_ID))
                    .thenReturn(Optional.empty());
            doThrow(new GroupArchivedException(11L)).when(ownerArchiveGate).requireNotArchived(OwnerType.GROUP, 11L);

            assertThatThrownBy(() -> service.redeemInviteLink("tok", principal(REDEEMER_ID)))
                    .isInstanceOf(GroupArchivedException.class);
            verify(inviteLinkRepository, never()).decrementUsesRemaining(anyLong());
            verify(inviteLinkRedemptionRepository, never()).insertIfAbsent(anyLong(), anyLong(), any());
        }

        /** A capped GROUP link (11) that an archive revoked: {@code revokedAt} set, {@code revokedById} null. */
        private InviteLink archiveRevokedGroupLink() {
            InviteLink link = activeLink(5L);
            link.setOwnerType(OwnerType.GROUP);
            link.setOwnerId(11L);
            link.setMaxUses(3);
            link.setUsesRemaining(3);
            link.setRevokedAt(Instant.now());
            return link;
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private InviteLink activeLink(Long id) {
        InviteLink link = new InviteLink();
        link.setId(id);
        link.setOwnerType(OwnerType.LEAGUE);
        link.setOwnerId(10L);
        link.setCreatedById(1L);
        link.setToken("token-" + id);
        link.setRole(MembershipRole.MEMBER);
        return link;
    }
}
