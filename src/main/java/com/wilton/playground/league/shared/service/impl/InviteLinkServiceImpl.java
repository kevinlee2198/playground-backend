package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InviteLinkExhaustedException;
import com.wilton.playground.league.exception.InviteLinkExpiredException;
import com.wilton.playground.league.exception.InviteLinkNotFoundException;
import com.wilton.playground.league.exception.InviteLinkRevokedException;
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
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.InviteLinkService;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;
import com.wilton.playground.user.service.PlaygroundUserService;
import jakarta.persistence.EntityManager;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InviteLinkServiceImpl implements InviteLinkService {

    private static final Logger log = LoggerFactory.getLogger(InviteLinkServiceImpl.class);

    /** Cerbos resource kind — mirrors {@code cerbos/policies/invite_link.yaml}. */
    static final String INVITE_LINK_RESOURCE_KIND = ResourceKinds.INVITE_LINK;

    private static final int TOKEN_BYTES = 32;

    private final EntityManager entityManager;
    private final InviteLinkRepository inviteLinkRepository;
    private final InviteLinkRedemptionRepository inviteLinkRedemptionRepository;
    private final LeagueRateLimiter rateLimiter;
    private final LeagueMembershipFacade leagueMembershipFacade;
    private final GroupMembershipFacade groupMembershipFacade;
    private final LeaguePlayerFacade leaguePlayerFacade;
    private final LeaguePermissionContext permissionContext;
    private final InvitationOwnerReadGate ownerReadGate;
    private final OwnerArchiveGate ownerArchiveGate;
    private final LeagueMembershipRepository leagueMembershipRepository;
    private final GroupMembershipRepository groupMembershipRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final PlaygroundUserService playgroundUserService;
    private final SecureRandom secureRandom;

    @Autowired
    public InviteLinkServiceImpl(
            EntityManager entityManager,
            InviteLinkRepository inviteLinkRepository,
            InviteLinkRedemptionRepository inviteLinkRedemptionRepository,
            LeagueRateLimiter rateLimiter,
            LeagueMembershipFacade leagueMembershipFacade,
            GroupMembershipFacade groupMembershipFacade,
            LeaguePlayerFacade leaguePlayerFacade,
            LeaguePermissionContext permissionContext,
            InvitationOwnerReadGate ownerReadGate,
            OwnerArchiveGate ownerArchiveGate,
            LeagueMembershipRepository leagueMembershipRepository,
            GroupMembershipRepository groupMembershipRepository,
            ApplicationEventPublisher eventPublisher,
            PlaygroundUserService playgroundUserService) {
        this.entityManager = entityManager;
        this.inviteLinkRepository = inviteLinkRepository;
        this.inviteLinkRedemptionRepository = inviteLinkRedemptionRepository;
        this.rateLimiter = rateLimiter;
        this.leagueMembershipFacade = leagueMembershipFacade;
        this.groupMembershipFacade = groupMembershipFacade;
        this.leaguePlayerFacade = leaguePlayerFacade;
        this.permissionContext = permissionContext;
        this.ownerReadGate = ownerReadGate;
        this.ownerArchiveGate = ownerArchiveGate;
        this.leagueMembershipRepository = leagueMembershipRepository;
        this.groupMembershipRepository = groupMembershipRepository;
        this.eventPublisher = eventPublisher;
        this.playgroundUserService = playgroundUserService;
        this.secureRandom = new SecureRandom();
    }

    @Override
    @Transactional
    public CreateInviteLinkResult createInviteLink(CreateInviteLinkRequest request, PlaygroundPrincipal principal) {
        // Authorize before reveal: a caller who cannot read the owner learns nothing about it.
        ownerReadGate.requireReadable(
                request.ownerType(),
                request.ownerId(),
                principal,
                () -> new InvitationOwnerNotFoundException(request.ownerType(), request.ownerId()));
        // Cerbos: only owner admins may mint links.
        permissionContext.assertOwnerAdmin(
                principal,
                ownerResource(request.ownerType(), request.ownerId(), null, Map.of()),
                request.ownerType(),
                request.ownerId(),
                PlaygroundResourceAction.CREATE);
        // Archived owners mint no links; the gate runs before validation and the rate limit.
        ownerArchiveGate.requireNotArchived(request.ownerType(), request.ownerId());

        if (request.maxUses() != null && request.maxUses() <= 0) {
            throw new InvalidInputException("maxUses", "MUST_BE_POSITIVE");
        }
        if (request.expiresAt() != null && request.expiresAt().isBefore(Instant.now())) {
            throw new InvalidInputException("expiresAt", "MUST_BE_FUTURE");
        }

        rateLimiter.tryConsumeOrThrow("createInviteLink:" + principal.id() + ":" + request.ownerId(), 1);

        String plaintextToken = generateToken();

        InviteLink link = new InviteLink();
        link.setOwnerType(request.ownerType());
        link.setOwnerId(request.ownerId());
        link.setCreatedById(principal.id());
        link.setToken(plaintextToken);
        link.setRole(MembershipRole.MEMBER);
        link.setMaxUses(request.maxUses());
        link.setUsesRemaining(request.maxUses());
        link.setExpiresAt(request.expiresAt());

        InviteLink saved = inviteLinkRepository.save(link);
        log.debug("Created invite link {} for owner {}:{}", saved.getId(), request.ownerType(), request.ownerId());
        return new CreateInviteLinkResult(saved, plaintextToken);
    }

    @Override
    @Transactional
    public InviteLink revokeInviteLink(Long linkId, PlaygroundPrincipal principal) {
        InviteLink link =
                inviteLinkRepository.findById(linkId).orElseThrow(() -> InviteLinkNotFoundException.byId(linkId));
        // Authorize before reveal: invite links are readable by owner admins only.
        permissionContext.requireReadable(
                principal, linkResource(link, Map.of()), () -> InviteLinkNotFoundException.byId(linkId));
        permissionContext.assertOwnerAdmin(
                principal,
                linkResource(link, Map.of()),
                link.getOwnerType(),
                link.getOwnerId(),
                PlaygroundResourceAction.REVOKE);
        if (link.getRevokedAt() != null) {
            // Idempotent per schema contract.
            return link;
        }
        link.setRevokedAt(Instant.now());
        link.setRevokedById(principal.id());
        return inviteLinkRepository.save(link);
    }

    @Override
    @Transactional
    public RedeemInviteLinkResult redeemInviteLink(String token, PlaygroundPrincipal principal) {
        InviteLink link = inviteLinkRepository.findByToken(token).orElseThrow(InviteLinkNotFoundException::byToken);

        // Explicit state checks BEFORE the atomic decrement so we can surface the precise error
        // type (revoked vs expired vs exhausted). The atomic decrement is then the last line of
        // defence against concurrent redeems. Only an Admin's revoke is answered here: a link the
        // archive revoked (revokedById null) goes on to the owner gate below.
        if (link.getRevokedById() != null) {
            throw new InviteLinkRevokedException(link.getId());
        }
        if (link.getExpiresAt() != null && link.getExpiresAt().isBefore(Instant.now())) {
            throw new InviteLinkExpiredException(link.getId());
        }

        // Already-redeemed by this user → no-op (still success, no decrement). Per schema,
        // re-visiting a link as a prior redeemer is silent success regardless of the current
        // uses_remaining. A prior redeemer who has since left is told when the owner is archived;
        // on an active owner they keep this answer.
        if (inviteLinkRedemptionRepository.existsByInviteLinkIdAndUserId(link.getId(), principal.id())) {
            if (!isCurrentMember(link, principal.id())) {
                ownerArchiveGate.requireNotArchived(link.getOwnerType(), link.getOwnerId());
            }
            return new RedeemInviteLinkResult(link, true);
        }

        if (link.getUsesRemaining() != null && link.getUsesRemaining() <= 0) {
            throw new InviteLinkExhaustedException(link.getId());
        }

        // Cerbos: the policy grants `redeem` to any authenticated user once the service has
        // confirmed the token is non-revoked, non-expired, and has uses remaining.
        Map<String, PermissionAttribute> tokenValidAttr = Map.of("tokenValid", PermissionAttribute.boolValue(true));
        permissionContext.assertAllowed(principal, linkResource(link, tokenValidAttr), PlaygroundResourceAction.REDEEM);

        // The owner share lock comes before the link row locks below (the claim's foreign key check, the decrement),
        // the order archive takes them in.
        // An archive-revoked link on an owner the gate passes is still revoked.
        ownerArchiveGate.requireNotArchived(link.getOwnerType(), link.getOwnerId());
        if (link.getRevokedAt() != null) {
            throw new InviteLinkRevokedException(link.getId());
        }

        // The redemption row is the claim, taken before the decrement: when the same user's overlapping request
        // has already redeemed, this one is the prior-redeemer answer and uses nothing.
        if (inviteLinkRedemptionRepository.insertIfAbsent(link.getId(), principal.id(), Instant.now()) == 0) {
            // The other request made the caller a member: drop the non-member roles memoised by the REDEEM check
            // and show the link as that request left it, as a second visit would see it.
            principal.attributes().clear();
            entityManager.refresh(link);
            return new RedeemInviteLinkResult(link, true);
        }

        // Capped link: atomic decrement. Unlimited link (usesRemaining == null): skip.
        if (link.getUsesRemaining() != null) {
            int updated = inviteLinkRepository.decrementUsesRemaining(link.getId());
            if (updated == 0) {
                // Decrement failed — either exhausted (most likely) or a racing revoke/expiry.
                throw new InviteLinkExhaustedException(link.getId());
            }
            // Re-read the row this transaction has just locked and decremented, so callers see the real
            // usesRemaining and the entity stays clean: flushing a stale count would undo a concurrent redeem.
            entityManager.refresh(link);
        }

        // Create the membership (and, for a league, the redeemer's LeaguePlayer) in the owning aggregate.
        if (link.getOwnerType() == OwnerType.LEAGUE) {
            leagueMembershipFacade.createOrReactivate(
                    link.getOwnerId(), principal.id(), toLeagueRole(link.getRole()), link.getCreatedById());
            leaguePlayerFacade.createOrReactivate(
                    link.getOwnerId(), principal.id(), JoiningPlayerDisplayName.of(playgroundUserService, principal));
        } else {
            groupMembershipFacade.createOrReactivate(
                    link.getOwnerId(), principal.id(), toGroupRole(link.getRole()), link.getCreatedById());
        }

        eventPublisher.publishEvent(new InviteLinkRedeemedEvent(
                link.getId(), link.getOwnerType(), link.getOwnerId(), link.getCreatedById(), principal.id()));
        log.debug("Invite link {} redeemed by user {}", link.getId(), principal.id());
        // The caller gained a membership; drop the roles memoised by the REDEEM check above.
        principal.attributes().clear();
        return new RedeemInviteLinkResult(link, false);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<InviteLink> listForOwner(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            boolean includeInactive,
            Scrollable scrollable,
            PlaygroundPrincipal principal) {
        if (!permissionContext.isOwnerListAllowed(
                principal, INVITE_LINK_RESOURCE_KIND, ownerType, ownerId, organizationId)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        return inviteLinkRepository.scrollForOwner(
                ownerType,
                ownerId,
                includeInactive,
                Instant.now(),
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }

    private boolean isCurrentMember(InviteLink link, Long userId) {
        return switch (link.getOwnerType()) {
            case LEAGUE ->
                leagueMembershipRepository
                        .findByLeagueIdAndUserIdAndDepartedAtIsNull(link.getOwnerId(), userId)
                        .isPresent();
            case GROUP ->
                groupMembershipRepository
                        .findByGroupIdAndUserIdAndDepartedAtIsNull(link.getOwnerId(), userId)
                        .isPresent();
        };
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

    /** Base invite_link resource with owner attrs. {@code extra} is overlaid on top. */
    private PermissionResource ownerResource(
            OwnerType ownerType, Long ownerId, Long resourceId, Map<String, PermissionAttribute> extra) {
        Map<String, PermissionAttribute> attrs = new HashMap<>(permissionContext.ownerAttributes(ownerType, ownerId));
        attrs.putAll(extra);
        PermissionResource.Builder builder =
                PermissionResource.builder().kind(INVITE_LINK_RESOURCE_KIND).attributes(attrs);
        if (resourceId != null) {
            builder.id(resourceId.toString());
        }
        return builder.build();
    }

    private PermissionResource linkResource(InviteLink link, Map<String, PermissionAttribute> extra) {
        return ownerResource(link.getOwnerType(), link.getOwnerId(), link.getId(), extra);
    }
}
