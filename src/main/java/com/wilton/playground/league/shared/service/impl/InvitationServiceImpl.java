package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.EmailInvitationsUnavailableException;
import com.wilton.playground.league.exception.InvitationAlreadyRespondedException;
import com.wilton.playground.league.exception.InvitationBatchCapExceededException;
import com.wilton.playground.league.exception.InvitationExpiredException;
import com.wilton.playground.league.exception.InvitationNotFoundException;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InvitationRecipientMismatchException;
import com.wilton.playground.league.shared.api.GroupMembershipFacade;
import com.wilton.playground.league.shared.api.LeagueMembershipFacade;
import com.wilton.playground.league.shared.api.LeaguePlayerFacade;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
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
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.InvitationRecipient;
import com.wilton.playground.league.shared.service.dto.InvitePreview;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InvitationServiceImpl implements InvitationService {

    private static final Logger log = LoggerFactory.getLogger(InvitationServiceImpl.class);

    /** Cerbos resource kind — mirrors {@code cerbos/policies/invitation.yaml}. */
    static final String INVITATION_RESOURCE_KIND = ResourceKinds.INVITATION;

    /** Per requirements §3.16 / schema: max 200 recipients per sendInvitations call. */
    static final int MAX_BATCH_RECIPIENTS = 200;

    /** Design §4: 7-day invitation TTL. */
    static final Duration INVITATION_TTL = Duration.ofDays(7);

    /**
     * 32 random bytes base64-url encoded without padding → 43 chars. Fits the VARCHAR(64) token
     * column and is large enough to be infeasible to brute-force.
     */
    private static final int TOKEN_BYTES = 32;

    private final EntityManager entityManager;
    private final InvitationRepository invitationRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final LeagueRateLimiter rateLimiter;
    private final LeagueMembershipFacade leagueMembershipFacade;
    private final GroupMembershipFacade groupMembershipFacade;
    private final LeaguePlayerFacade leaguePlayerFacade;
    private final LeaguePermissionContext permissionContext;
    private final InvitationOwnerReadGate ownerReadGate;
    private final OwnerArchiveGate ownerArchiveGate;
    private final PlaygroundUserService playgroundUserService;
    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;
    private final LeagueMembershipRepository leagueMembershipRepository;
    private final GroupMembershipRepository groupMembershipRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final SecureRandom secureRandom;

    @Autowired
    public InvitationServiceImpl(
            EntityManager entityManager,
            InvitationRepository invitationRepository,
            InviteLinkRepository inviteLinkRepository,
            LeagueRateLimiter rateLimiter,
            LeagueMembershipFacade leagueMembershipFacade,
            GroupMembershipFacade groupMembershipFacade,
            LeaguePlayerFacade leaguePlayerFacade,
            LeaguePermissionContext permissionContext,
            InvitationOwnerReadGate ownerReadGate,
            OwnerArchiveGate ownerArchiveGate,
            PlaygroundUserService playgroundUserService,
            LeagueRepository leagueRepository,
            GroupRepository groupRepository,
            LeagueMembershipRepository leagueMembershipRepository,
            GroupMembershipRepository groupMembershipRepository,
            ApplicationEventPublisher eventPublisher) {
        this.entityManager = entityManager;
        this.invitationRepository = invitationRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.rateLimiter = rateLimiter;
        this.leagueMembershipFacade = leagueMembershipFacade;
        this.groupMembershipFacade = groupMembershipFacade;
        this.leaguePlayerFacade = leaguePlayerFacade;
        this.permissionContext = permissionContext;
        this.ownerReadGate = ownerReadGate;
        this.ownerArchiveGate = ownerArchiveGate;
        this.playgroundUserService = playgroundUserService;
        this.leagueRepository = leagueRepository;
        this.groupRepository = groupRepository;
        this.leagueMembershipRepository = leagueMembershipRepository;
        this.groupMembershipRepository = groupMembershipRepository;
        this.eventPublisher = eventPublisher;
        this.secureRandom = new SecureRandom();
    }

    @Override
    @Transactional
    public SendInvitationsResult sendInvitations(SendInvitationsRequest request, PlaygroundPrincipal principal) {
        ownerReadGate.requireReadable(
                request.ownerType(),
                request.ownerId(),
                principal,
                () -> new InvitationOwnerNotFoundException(request.ownerType(), request.ownerId()));
        // Cerbos: only owner admins (derived roles league_admin / group_admin) may send.
        permissionContext.assertOwnerAdmin(
                principal,
                ownerResource(request.ownerType(), request.ownerId(), null, Map.of()),
                request.ownerType(),
                request.ownerId(),
                PlaygroundResourceAction.SEND);
        // Archived owners accept no invitations. The gate share-locks the owner row, so it runs before any
        // invitation row is read or written, and before the empty, cap and email checks.
        ownerArchiveGate.requireNotArchived(request.ownerType(), request.ownerId());

        List<InvitationRecipient> recipients = request.recipients();
        if (recipients == null || recipients.isEmpty()) {
            return new SendInvitationsResult(List.of(), List.of());
        }
        if (recipients.size() > MAX_BATCH_RECIPIENTS) {
            throw new InvitationBatchCapExceededException(recipients.size(), MAX_BATCH_RECIPIENTS);
        }
        // Email delivery is not available yet: reject the whole batch before the rate limit and any write.
        if (recipients.stream().anyMatch(recipient -> recipient.email() != null)) {
            throw new EmailInvitationsUnavailableException();
        }

        // Dedupe within batch: preserve first-occurrence order, collapse repeats by (user|email).
        Map<String, InvitationRecipient> uniqueByKey = new LinkedHashMap<>();
        List<String> skippedDuplicateKeys = new ArrayList<>();
        for (InvitationRecipient recipient : recipients) {
            InvitationRecipient normalized = normalize(recipient);
            String key = normalized.dedupeKey();
            if (uniqueByKey.containsKey(key)) {
                skippedDuplicateKeys.add(key);
            } else {
                uniqueByKey.put(key, normalized);
            }
        }

        // Single rate-limit consumption for the whole batch (tokens = unique recipient count).
        rateLimiter.tryConsumeOrThrow(
                "sendInvitations:" + principal.id() + ":" + request.ownerId(), uniqueByKey.size());

        MembershipRole role = request.role() != null ? request.role() : MembershipRole.MEMBER;
        Instant now = Instant.now();
        Instant expiresAt = now.plus(INVITATION_TTL);

        List<Invitation> persisted = new ArrayList<>();
        for (InvitationRecipient recipient : uniqueByKey.values()) {
            // Auto-revoke any prior SENT invitation for the same (owner, recipient) per §4.14, unless a request
            // that answered it has committed since the lookup: the locked re-read shows that answer, which stays.
            Optional<Invitation> priorOpt = findPriorSent(request.ownerType(), request.ownerId(), recipient);
            priorOpt.ifPresent(prior -> {
                lockForTransition(prior);
                if (prior.getStatus() != InvitationStatus.SENT) {
                    return;
                }
                prior.setStatus(InvitationStatus.REVOKED);
                prior.setLastEventAt(now);
                // Flushed now: Hibernate flushes inserts before updates, so a deferred revoke would leave this
                // row SENT when the new row below hits the pending unique index. After the owner gate.
                invitationRepository.saveAndFlush(prior);
            });

            Invitation invitation = new Invitation();
            invitation.setOwnerType(request.ownerType());
            invitation.setOwnerId(request.ownerId());
            invitation.setInviteeUserId(recipient.userId());
            invitation.setEmail(recipient.email());
            invitation.setInvitedById(principal.id());
            invitation.setRole(role);
            invitation.setStatus(InvitationStatus.SENT);
            invitation.setToken(generateToken());
            invitation.setExpiresAt(expiresAt);
            invitation.setSentAt(now);
            invitation.setLastEventAt(now);

            Invitation saved = invitationRepository.save(invitation);
            persisted.add(saved);
            eventPublisher.publishEvent(new InvitationSentEvent(
                    saved.getId(),
                    saved.getOwnerType(),
                    saved.getOwnerId(),
                    saved.getInviteeUserId(),
                    saved.getInvitedById()));
        }

        log.debug(
                "Sent {} invitations for owner {}:{} (skipped {} duplicates)",
                persisted.size(),
                request.ownerType(),
                request.ownerId(),
                skippedDuplicateKeys.size());
        return new SendInvitationsResult(persisted, skippedDuplicateKeys);
    }

    @Override
    @Transactional
    public Invitation resendInvitation(Long invitationId, PlaygroundPrincipal principal) {
        Invitation invitation = requireReadableInvitationAndOwner(invitationId, principal);
        // Cerbos: resend reuses the `send` action — only owner admins may resend.
        permissionContext.assertOwnerAdmin(
                principal,
                invitationResource(invitation),
                invitation.getOwnerType(),
                invitation.getOwnerId(),
                PlaygroundResourceAction.SEND);
        // Before the lifecycle check: an admin of an archived owner gets the archived answer even for an
        // invitation the archive revoked, or one still SENT on an owner archived before the revoke existed.
        ownerArchiveGate.requireNotArchived(invitation.getOwnerType(), invitation.getOwnerId());
        lockForTransition(invitation);
        requireSentAndUnexpired(invitation);

        rateLimiter.tryConsumeOrThrow("resendInvitation:" + invitationId, 1);

        Instant now = Instant.now();
        invitation.setExpiresAt(now.plus(INVITATION_TTL));
        invitation.setLastEventAt(now);
        // No token rotation — per requirements §4.11.
        return invitationRepository.save(invitation);
    }

    @Override
    @Transactional
    public Invitation revokeInvitation(Long invitationId, PlaygroundPrincipal principal) {
        Invitation invitation = requireReadableInvitationAndOwner(invitationId, principal);
        permissionContext.assertOwnerAdmin(
                principal,
                invitationResource(invitation),
                invitation.getOwnerType(),
                invitation.getOwnerId(),
                PlaygroundResourceAction.REVOKE);
        lockForTransition(invitation);
        if (invitation.getStatus() != InvitationStatus.SENT) {
            throw new InvitationAlreadyRespondedException(invitationId, invitation.getStatus());
        }

        Instant now = Instant.now();
        invitation.setStatus(InvitationStatus.REVOKED);
        invitation.setLastEventAt(now);
        return invitationRepository.save(invitation);
    }

    @Override
    @Transactional
    public Invitation acceptInvitation(AcceptInvitationRequest request, PlaygroundPrincipal principal) {
        Invitation invitation = resolveInvitation(request, principal);
        // Authorize before revealing the lifecycle: only the recipient learns that the invitation
        // is expired or already answered; anyone else gets `InvitationRecipientMismatchError`.
        boolean tokenMatches = request.hasToken() && request.token().equals(invitation.getToken());
        assertRecipient(
                principal,
                invitationResourceForAccept(invitation, tokenMatches, recipientMatches(invitation, principal)),
                PlaygroundResourceAction.ACCEPT);
        // An archived owner: its recipient is told so for an invitation that would otherwise work, including one
        // the archive revoked. Expired and answered invitations keep their answers. The gate share-locks the owner
        // row before any membership or invitation write, and only an invitation that reaches it is locked and
        // re-read, so the owner row is always locked first. One that skips the gate (answered, or expired) fails
        // the check below on its first read, without the invitation lock: a re-read could find it renewed by a
        // resend committed meanwhile and let it reach the membership step, which would lock the owner row second.
        InvitationStatus status = invitation.getStatus();
        if ((status == InvitationStatus.SENT || status == InvitationStatus.REVOKED) && !isExpired(invitation)) {
            ownerArchiveGate.requireNotArchived(invitation.getOwnerType(), invitation.getOwnerId());
            lockForTransition(invitation);
        }
        requireSentAndUnexpired(invitation);

        // Delegate membership + player creation to the owner-specific facade. In PR 4 these are
        // no-op defaults; PR 5 / PR 8 provide real impls.
        if (invitation.getOwnerType() == OwnerType.LEAGUE) {
            leagueMembershipFacade.createOrReactivate(
                    invitation.getOwnerId(),
                    principal.id(),
                    toLeagueRole(invitation.getRole()),
                    invitation.getInvitedById());
            leaguePlayerFacade.createOrReactivate(
                    invitation.getOwnerId(),
                    principal.id(),
                    JoiningPlayerDisplayName.of(playgroundUserService, principal));
        } else {
            groupMembershipFacade.createOrReactivate(
                    invitation.getOwnerId(),
                    principal.id(),
                    toGroupRole(invitation.getRole()),
                    invitation.getInvitedById());
        }

        Instant now = Instant.now();
        invitation.setStatus(InvitationStatus.ACCEPTED);
        invitation.setAcceptedByUserId(principal.id());
        invitation.setLastEventAt(now);
        Invitation saved = invitationRepository.save(invitation);
        eventPublisher.publishEvent(new InvitationAcceptedEvent(
                saved.getId(), saved.getOwnerType(), saved.getOwnerId(), saved.getInvitedById(), principal.id()));
        // The caller gained a membership; drop the roles memoised by the ACCEPT check above.
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional
    public Invitation declineInvitation(Long invitationId, PlaygroundPrincipal principal) {
        Invitation invitation = requireReadableInvitation(invitationId, principal);
        // Decline takes no token, so only the invitee identity rule can match.
        assertRecipient(
                principal, invitationResourceForAccept(invitation, false, false), PlaygroundResourceAction.DECLINE);
        lockForTransition(invitation);
        requireSentAndUnexpired(invitation);

        Instant now = Instant.now();
        invitation.setStatus(InvitationStatus.DECLINED);
        invitation.setLastEventAt(now);
        Invitation saved = invitationRepository.save(invitation);
        eventPublisher.publishEvent(new InvitationDeclinedEvent(
                saved.getId(), saved.getOwnerType(), saved.getOwnerId(), saved.getInvitedById(), principal.id()));
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Invitation> listForOwner(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            InvitationStatus status,
            Scrollable scrollable,
            PlaygroundPrincipal principal) {
        if (!permissionContext.isOwnerListAllowed(
                principal, INVITATION_RESOURCE_KIND, ownerType, ownerId, organizationId)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        if (status == null) {
            return invitationRepository.findByOwnerTypeAndOwnerId(
                    ownerType, ownerId, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        if (status == InvitationStatus.SENT) {
            return invitationRepository.findByOwnerTypeAndOwnerIdAndStatusAndExpiresAtAfter(
                    ownerType,
                    ownerId,
                    status,
                    Instant.now(),
                    scrollable.position(),
                    scrollable.limit(),
                    scrollable.sort());
        }
        return invitationRepository.findByOwnerTypeAndOwnerIdAndStatus(
                ownerType, ownerId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional
    public int expireOverdueInvitations(Instant now) {
        return invitationRepository.expireOverdue(InvitationStatus.SENT, InvitationStatus.EXPIRED, now);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InvitePreview> resolveInvite(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }

        // Invitation token lookup first.
        Optional<Invitation> invitation = invitationRepository.findByTokenAndStatus(token, InvitationStatus.SENT);
        if (invitation.isPresent()) {
            Invitation inv = invitation.get();
            if (inv.getExpiresAt() != null && inv.getExpiresAt().isBefore(Instant.now())) {
                return Optional.empty();
            }
            return buildPreview(
                    inv.getOwnerType(),
                    inv.getOwnerId(),
                    inv.getInvitedById(),
                    InviteTokenKind.INVITATION,
                    inv.getExpiresAt(),
                    null,
                    false);
        }

        // Fall back to invite-link token lookup.
        return inviteLinkRepository.findByToken(token).flatMap(link -> {
            // revokedAt set with no revokedById marks a link the archive revoked; an Admin's revoke sets revokedById.
            boolean revokedByArchive = link.getRevokedAt() != null && link.getRevokedById() == null;
            if (link.getRevokedAt() != null && !revokedByArchive) {
                return Optional.empty();
            }
            if (link.getExpiresAt() != null && link.getExpiresAt().isBefore(Instant.now())) {
                return Optional.empty();
            }
            if (link.getUsesRemaining() != null && link.getUsesRemaining() <= 0) {
                return Optional.empty();
            }
            return buildPreview(
                    link.getOwnerType(),
                    link.getOwnerId(),
                    link.getCreatedById(),
                    InviteTokenKind.INVITE_LINK,
                    link.getExpiresAt(),
                    link.getUsesRemaining(),
                    revokedByArchive);
        });
    }

    /**
     * Anonymous-reachable: reveals only owner name, sport, a coarsened member count (exact only for
     * PUBLIC leagues), the inviter and up to three admins. Empty when the owner no longer exists. An
     * archived owner yields {@code ownerArchived = true} with status REVOKED (the token would work on an
     * active owner); a link the archive revoked on an owner that is not archived yields empty.
     */
    private Optional<InvitePreview> buildPreview(
            OwnerType ownerType,
            Long ownerId,
            Long invitedByUserId,
            InviteTokenKind kind,
            Instant expiresAt,
            Integer usesRemaining,
            boolean revokedByArchive) {
        if (ownerType == OwnerType.LEAGUE) {
            return leagueRepository.findById(ownerId).flatMap(league -> {
                boolean archived = league.getStatus() == LeagueStatus.ARCHIVED;
                if (revokedByArchive && !archived) {
                    return Optional.empty();
                }
                long count = leagueMembershipRepository.countByLeagueIdAndDepartedAtIsNull(ownerId);
                List<Long> adminUserIds = leagueMembershipRepository
                        .findTop3ByLeagueIdAndRoleAndDepartedAtIsNullOrderByAcceptedAtAscIdAsc(
                                ownerId, LeagueRole.ADMIN)
                        .stream()
                        .map(LeagueMembership::getUserId)
                        .toList();
                int memberCount =
                        league.getVisibility() == LeagueVisibility.PUBLIC ? (int) count : coarsenMemberCount(count);
                return Optional.of(new InvitePreview(
                        league.getName(),
                        ownerType,
                        ownerId,
                        league.getSportType(),
                        memberCount,
                        invitedByUserId,
                        adminUserIds,
                        kind,
                        archived ? InvitationStatus.REVOKED : InvitationStatus.SENT,
                        expiresAt,
                        usesRemaining,
                        archived));
            });
        }
        return groupRepository.findById(ownerId).flatMap(group -> {
            boolean archived = group.getStatus() == GroupStatus.ARCHIVED;
            if (revokedByArchive && !archived) {
                return Optional.empty();
            }
            long count = groupMembershipRepository.countByGroupIdAndDepartedAtIsNull(ownerId);
            List<Long> adminUserIds = groupMembershipRepository
                    .findTop3ByGroupIdAndRoleAndDepartedAtIsNullOrderByAcceptedAtAscIdAsc(ownerId, GroupRole.ADMIN)
                    .stream()
                    .map(GroupMembership::getUserId)
                    .toList();
            return Optional.of(new InvitePreview(
                    group.getName(),
                    ownerType,
                    ownerId,
                    group.getSportType(),
                    coarsenMemberCount(count),
                    invitedByUserId,
                    adminUserIds,
                    kind,
                    archived ? InvitationStatus.REVOKED : InvitationStatus.SENT,
                    expiresAt,
                    usesRemaining,
                    archived));
        });
    }

    /** Floor to the nearest 5, minimum 5, so non-public headcounts are not leaked precisely. */
    static int coarsenMemberCount(long count) {
        return (int) Math.max(5, (count / 5) * 5);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * By token: holding the token is the read, so the row is found whatever its status and the
     * {@code ACCEPT} check decides before the status is revealed. By id: the {@code read} check.
     */
    private Invitation resolveInvitation(AcceptInvitationRequest request, PlaygroundPrincipal principal) {
        if (request.hasToken()) {
            return invitationRepository
                    .findByToken(request.token())
                    .orElseThrow(() -> new InvitationNotFoundException("Invitation not found for token"));
        }
        return requireReadableInvitation(request.invitationId(), principal);
    }

    /** Loads the invitation and requires {@code invitation:read}; unreadable is reported as not found. */
    private Invitation requireReadableInvitation(Long invitationId, PlaygroundPrincipal principal) {
        Invitation invitation = requireInvitationById(invitationId);
        permissionContext.requireReadable(
                principal, invitationResource(invitation), () -> new InvitationNotFoundException(invitationId));
        return invitation;
    }

    /**
     * {@link #requireReadableInvitation} plus the owner read gate, for the owner-admin actions whose
     * denial names the owner: an invitee of an UNLISTED league reads the invitation but must not learn
     * the league's id from {@code InsufficientLeagueRoleError}, so an unreadable owner is not found too.
     */
    private Invitation requireReadableInvitationAndOwner(Long invitationId, PlaygroundPrincipal principal) {
        Invitation invitation = requireReadableInvitation(invitationId, principal);
        ownerReadGate.requireReadable(
                invitation.getOwnerType(),
                invitation.getOwnerId(),
                principal,
                () -> new InvitationNotFoundException(invitationId));
        return invitation;
    }

    /** Recipient-only action check (accept / decline); a denial (logged by {@code assertAllowed}) is a mismatch. */
    private void assertRecipient(
            PlaygroundPrincipal principal, PermissionResource resource, PlaygroundResourceAction action) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            throw new InvitationRecipientMismatchException();
        }
    }

    private Invitation requireInvitationById(Long invitationId) {
        if (invitationId == null) {
            throw new InvitationNotFoundException("Invitation id is required");
        }
        return invitationRepository
                .findById(invitationId)
                .orElseThrow(() -> new InvitationNotFoundException(invitationId));
    }

    /**
     * Locks the invitation row until commit and re-reads it into {@code invitation}, so the lifecycle check sees the
     * row as a concurrent change committed it, and the whole-row save that follows cannot overwrite that change. Runs
     * after authorization, and after the owner lock in the methods that take one: owner row first, then invitation.
     */
    private void lockForTransition(Invitation invitation) {
        entityManager.refresh(invitation, LockModeType.PESSIMISTIC_WRITE);
    }

    private void requireSentAndUnexpired(Invitation invitation) {
        if (invitation.getStatus() != InvitationStatus.SENT) {
            throw new InvitationAlreadyRespondedException(invitation.getId(), invitation.getStatus());
        }
        if (invitation.getExpiresAt() != null && invitation.getExpiresAt().isBefore(Instant.now())) {
            throw new InvitationExpiredException(invitation.getId());
        }
    }

    private Optional<Invitation> findPriorSent(OwnerType ownerType, Long ownerId, InvitationRecipient recipient) {
        if (recipient.userId() != null) {
            return invitationRepository.findByOwnerTypeAndOwnerIdAndInviteeUserIdAndStatus(
                    ownerType, ownerId, recipient.userId(), InvitationStatus.SENT);
        }
        return invitationRepository.findByOwnerTypeAndOwnerIdAndEmailAndStatus(
                ownerType, ownerId, recipient.email(), InvitationStatus.SENT);
    }

    private InvitationRecipient normalize(InvitationRecipient recipient) {
        if (recipient.email() != null) {
            return new InvitationRecipient(null, recipient.email().trim().toLowerCase(Locale.ROOT));
        }
        return recipient;
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private LeagueRole toLeagueRole(MembershipRole role) {
        return role == MembershipRole.ADMIN ? LeagueRole.ADMIN : LeagueRole.MEMBER;
    }

    private GroupRole toGroupRole(MembershipRole role) {
        return role == MembershipRole.ADMIN ? GroupRole.ADMIN : GroupRole.MEMBER;
    }

    // ---------------- Cerbos resource builders ----------------

    /**
     * Resource representing the owning aggregate (League/Group) for the pre-create {@code send}
     * check. The resource id is omitted because no invitation row exists yet.
     */
    private PermissionResource ownerResource(
            OwnerType ownerType, Long ownerId, Long resourceId, Map<String, PermissionAttribute> extra) {
        Map<String, PermissionAttribute> attrs = new HashMap<>(permissionContext.ownerAttributes(ownerType, ownerId));
        attrs.putAll(extra);
        PermissionResource.Builder builder =
                PermissionResource.builder().kind(INVITATION_RESOURCE_KIND).attributes(attrs);
        if (resourceId != null) {
            builder.id(resourceId.toString());
        }
        return builder.build();
    }

    /**
     * Resource for admin-scoped actions on an existing invitation (revoke, resend). Populates the
     * owner attributes plus invitation id / status / inviteeUserId / isExpired.
     */
    private PermissionResource invitationResource(Invitation invitation) {
        Map<String, PermissionAttribute> extra = new HashMap<>();
        extra.put(
                "status", PermissionAttribute.stringValue(invitation.getStatus().name()));
        extra.put("isExpired", PermissionAttribute.boolValue(isExpired(invitation)));
        if (invitation.getInviteeUserId() != null) {
            extra.put(
                    "inviteeUserId",
                    PermissionAttribute.stringValue(
                            invitation.getInviteeUserId().toString()));
        }
        return ownerResource(invitation.getOwnerType(), invitation.getOwnerId(), invitation.getId(), extra);
    }

    /**
     * Resource for the {@code accept} / {@code decline} actions. Adds {@code tokenMatches} — true only when the caller
     * supplied a token that matches the stored one — and {@code recipientMatches} (see {@link
     * #recipientMatches}). The Cerbos policy allows a token accept only when both are true.
     */
    private PermissionResource invitationResourceForAccept(
            Invitation invitation, boolean tokenMatches, boolean recipientMatches) {
        Map<String, PermissionAttribute> extra = new HashMap<>();
        extra.put(
                "status", PermissionAttribute.stringValue(invitation.getStatus().name()));
        extra.put("isExpired", PermissionAttribute.boolValue(isExpired(invitation)));
        extra.put("tokenMatches", PermissionAttribute.boolValue(tokenMatches));
        extra.put("recipientMatches", PermissionAttribute.boolValue(recipientMatches));
        if (invitation.getInviteeUserId() != null) {
            extra.put(
                    "inviteeUserId",
                    PermissionAttribute.stringValue(
                            invitation.getInviteeUserId().toString()));
        }
        return ownerResource(invitation.getOwnerType(), invitation.getOwnerId(), invitation.getId(), extra);
    }

    /**
     * True when the principal holds {@code EMAIL_VERIFIED} and its email equals the invitation's
     * email, ignoring case. Computed only from the persisted row and the principal, never from
     * request input.
     */
    private static boolean recipientMatches(Invitation invitation, PlaygroundPrincipal principal) {
        return principal.authorities().stream()
                        .anyMatch(a -> SecurityConstants.EMAIL_VERIFIED_AUTHORITY.equals(a.getAuthority()))
                && invitation.getEmail() != null
                && invitation.getEmail().equalsIgnoreCase(principal.email());
    }

    private static boolean isExpired(Invitation invitation) {
        return invitation.getExpiresAt() != null && invitation.getExpiresAt().isBefore(Instant.now());
    }
}
