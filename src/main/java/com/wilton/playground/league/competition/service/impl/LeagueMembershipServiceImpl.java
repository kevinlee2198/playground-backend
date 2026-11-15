package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent.MembershipAdded;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent.RoleChange;
import com.wilton.playground.league.competition.event.LeagueTeamCaptainChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.api.LeagueMembershipFacade;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeagueMembershipServiceImpl implements LeagueMembershipService, LeagueMembershipFacade {

    private static final Logger log = LoggerFactory.getLogger(LeagueMembershipServiceImpl.class);

    static final String MEMBERSHIP_RESOURCE_KIND = ResourceKinds.LEAGUE_MEMBERSHIP;

    private final LeagueMembershipRepository membershipRepository;
    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeaguePermissionContext permissionContext;
    private final OwnerArchiveGate ownerArchiveGate;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public LeagueMembershipServiceImpl(
            LeagueMembershipRepository membershipRepository,
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository leagueTeamRepository,
            LeaguePermissionContext permissionContext,
            OwnerArchiveGate ownerArchiveGate,
            ApplicationEventPublisher eventPublisher) {
        this.membershipRepository = membershipRepository;
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.permissionContext = permissionContext;
        this.ownerArchiveGate = ownerArchiveGate;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Facade entry bridging the primitive-long signature of {@link LeagueMembershipFacade} to the
     * service's typed method. Called from {@code InvitationService.acceptInvitation}.
     */
    @Override
    @Transactional
    public void createOrReactivate(long leagueId, long userId, LeagueRole role, long invitedById) {
        createOrReactivate(Long.valueOf(leagueId), Long.valueOf(userId), role, Long.valueOf(invitedById));
    }

    @Override
    @Transactional
    public LeagueMembership createOrReactivate(Long leagueId, Long userId, LeagueRole role, Long invitedById) {
        requireLeague(leagueId);
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, leagueId);
        Instant now = Instant.now();

        Optional<LeagueMembership> active =
                membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(leagueId, userId);
        if (active.isPresent()) {
            return active.get();
        }

        LeagueMembership membership = new LeagueMembership();
        membership.setLeagueId(leagueId);
        membership.setUserId(userId);
        membership.setRole(role);
        membership.setInvitedById(invitedById);
        membership.setAcceptedAt(now);
        LeagueMembership saved = membershipRepository.save(membership);

        eventPublisher.publishEvent(new LeagueMembershipChangedEvent(
                leagueId, List.of(new MembershipAdded(userId, role)), List.of(), List.of(), invitedById));
        log.debug("Membership added: league={}, user={}, role={}", leagueId, userId, role);
        return saved;
    }

    @Override
    @Transactional
    public LeagueMembership addMember(Long leagueId, Long userId, LeagueRole role, PlaygroundPrincipal principal) {
        League league = requireLeague(leagueId);
        // Admin gate: only league admins (or owning-org admins) may add members directly. The
        // invitation-accept flow does NOT come through here — it calls createOrReactivate via the
        // facade, where the invitee is authorized by the invitation token, not by an admin role.
        permissionContext.assertAllowed(principal, addMembershipResource(userId, league), PlaygroundResourceAction.ADD);
        LeagueMembership membership = createOrReactivate(leagueId, userId, role, principal.id());
        clearOwnRoleMemo(userId, principal);
        return membership;
    }

    @Override
    @Transactional
    public LeagueMembership promoteToAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal) {
        return changeRole(leagueId, userId, LeagueRole.ADMIN, principal, PlaygroundResourceAction.PROMOTE);
    }

    @Override
    @Transactional
    public LeagueMembership demoteFromAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal) {
        requireNotSoleAdmin(leagueId);
        return changeRole(leagueId, userId, LeagueRole.MEMBER, principal, PlaygroundResourceAction.DEMOTE);
    }

    @Override
    @Transactional
    public LeagueMembership removeMember(Long leagueId, Long userId, PlaygroundPrincipal principal) {
        League league = requireLeague(leagueId);
        LeagueMembership member = requireActive(leagueId, userId);
        permissionContext.assertAllowed(principal, membershipResource(member, league), PlaygroundResourceAction.REMOVE);
        if (member.getRole() == LeagueRole.ADMIN) {
            requireNotSoleAdmin(leagueId);
        }
        member.setDepartedAt(Instant.now());
        member.setDepartureReason(DepartureReason.REMOVED);
        LeagueMembership saved = membershipRepository.save(member);
        clearCaptaincy(leagueId, userId, principal.id());
        eventPublisher.publishEvent(
                new LeagueMembershipChangedEvent(leagueId, List.of(), List.of(userId), List.of(), principal.id()));
        clearOwnRoleMemo(userId, principal);
        return saved;
    }

    @Override
    @Transactional
    public LeagueMembership leaveLeague(Long leagueId, PlaygroundPrincipal principal) {
        League league = requireLeague(leagueId);
        LeagueMembership member = requireActive(leagueId, principal.id());
        permissionContext.assertAllowed(principal, membershipResource(member, league), PlaygroundResourceAction.LEAVE);
        if (member.getRole() == LeagueRole.ADMIN) {
            requireNotSoleAdmin(leagueId);
        }
        member.setDepartedAt(Instant.now());
        member.setDepartureReason(DepartureReason.LEFT);
        LeagueMembership saved = membershipRepository.save(member);
        clearCaptaincy(leagueId, principal.id(), principal.id());
        eventPublisher.publishEvent(new LeagueMembershipChangedEvent(
                leagueId, List.of(), List.of(principal.id()), List.of(), principal.id()));
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<LeagueMembership> findMembers(
            Long leagueId,
            LeagueRole role,
            MembershipState state,
            Scrollable scrollable,
            PlaygroundPrincipal principal) {
        if (isAnonymous(principal)) {
            return emptyWindow();
        }
        if (state == MembershipState.DEPARTED) {
            if (!departedVisibleLeagueIds(Set.of(leagueId), principal).contains(leagueId)) {
                return emptyWindow();
            }
            return membershipRepository.findByLeagueIdAndDepartedAtIsNotNull(
                    leagueId, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        League league = requireLeague(leagueId);
        PermissionResource roster =
                permissionContext.leagueMembershipOwnerResource(leagueId, league.getOrganizationId());
        if (!permissionContext.isAllowed(principal, roster, PlaygroundResourceAction.LIST)) {
            return emptyWindow();
        }
        if (role != null) {
            return membershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull(
                    leagueId, role, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return membershipRepository.findByLeagueIdAndDepartedAtIsNull(
                leagueId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    /**
     * Verdicts are memoised per principal in {@link LeaguePrincipalAttributes#ATTR_DEPARTED_VISIBLE_LEAGUES}, so only
     * ids not yet checked in this request reach Cerbos — in one {@code isAllowedMany} call. A league that no longer
     * exists is memoised as not visible.
     */
    @Override
    @Transactional(readOnly = true)
    public Set<Long> departedVisibleLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        if (isAnonymous(principal) || leagueIds.isEmpty()) {
            return Set.of();
        }
        ConcurrentMap<Long, Boolean> memo =
                principal.getAttribute(LeaguePrincipalAttributes.ATTR_DEPARTED_VISIBLE_LEAGUES, ConcurrentHashMap::new);
        Set<Long> misses = new HashSet<>();
        for (Long leagueId : leagueIds) {
            if (!memo.containsKey(leagueId)) {
                misses.add(leagueId);
            }
        }
        if (!misses.isEmpty()) {
            List<PermissionActionsOnResource> requests = new ArrayList<>();
            Map<PermissionResource, Long> idByResource = new IdentityHashMap<>();
            for (League league : leagueRepository.findByIdIn(misses)) {
                PermissionResource resource =
                        permissionContext.leagueMembershipOwnerResource(league.getId(), league.getOrganizationId());
                requests.add(new PermissionActionsOnResource(resource, PlaygroundResourceAction.LIST_DEPARTED));
                idByResource.put(resource, league.getId());
            }
            Set<Long> allowed = new HashSet<>();
            permissionContext.isAllowedMany(principal, requests).forEach((resource, byAction) -> {
                Long leagueId = idByResource.get(resource);
                if (leagueId != null && Boolean.TRUE.equals(byAction.get(PlaygroundResourceAction.LIST_DEPARTED))) {
                    allowed.add(leagueId);
                }
            });
            for (Long leagueId : misses) {
                memo.put(leagueId, allowed.contains(leagueId));
            }
        }
        Set<Long> visible = new HashSet<>();
        for (Long leagueId : leagueIds) {
            if (Boolean.TRUE.equals(memo.get(leagueId))) {
                visible.add(leagueId);
            }
        }
        return visible;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeagueMembership> findActiveForUserByLeagues(Collection<Long> leagueIds, Long userId) {
        if (leagueIds.isEmpty()) {
            return Map.of();
        }
        List<LeagueMembership> rows =
                membershipRepository.findByLeagueIdInAndUserIdAndDepartedAtIsNull(leagueIds, userId);
        Map<Long, LeagueMembership> result = new HashMap<>();
        for (LeagueMembership row : rows) {
            result.put(row.getLeagueId(), row);
        }
        return result;
    }

    private LeagueMembership changeRole(
            Long leagueId,
            Long userId,
            LeagueRole newRole,
            PlaygroundPrincipal principal,
            PlaygroundResourceAction action) {
        League league = requireLeague(leagueId);
        LeagueMembership member = requireActive(leagueId, userId);
        permissionContext.assertAllowed(principal, membershipResource(member, league), action);
        if (member.getRole() == newRole) {
            return member;
        }
        member.setRole(newRole);
        LeagueMembership saved = membershipRepository.save(member);
        eventPublisher.publishEvent(new LeagueMembershipChangedEvent(
                leagueId, List.of(), List.of(), List.of(new RoleChange(userId, newRole)), principal.id()));
        clearOwnRoleMemo(userId, principal);
        return saved;
    }

    /**
     * The caller's league/group/org roles are memoised on the request principal; when the write targeted the
     * caller, drop the memo so the same request's field resolvers re-load the post-write roles.
     */
    private static void clearOwnRoleMemo(Long userId, PlaygroundPrincipal principal) {
        if (userId.equals(principal.id())) {
            principal.attributes().clear();
        }
    }

    /**
     * Nulls the departed user's captaincy on every team in the league. Load-and-save rather than a bulk
     * UPDATE because {@code LeagueTeam} is {@code @Version}ed.
     */
    private void clearCaptaincy(Long leagueId, Long userId, Long actorId) {
        List<Long> seasonIds = seasonRepository.findByLeagueId(leagueId).stream()
                .map(Season::getId)
                .toList();
        if (seasonIds.isEmpty()) {
            return;
        }
        List<LeagueTeam> captained = leagueTeamRepository.findByCaptainUserIdAndSeasonIdIn(userId, seasonIds);
        if (captained.isEmpty()) {
            return;
        }
        for (LeagueTeam team : captained) {
            team.setCaptainUserId(null);
        }
        leagueTeamRepository.saveAll(captained);
        for (LeagueTeam team : captained) {
            eventPublisher.publishEvent(
                    new LeagueTeamCaptainChangedEvent(team.getId(), leagueId, userId, null, actorId));
        }
    }

    private static boolean isAnonymous(PlaygroundPrincipal principal) {
        return principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id());
    }

    /** Denied or anonymous roster reads: an empty, last window — no rows are fetched, so paging stays keyset-correct. */
    private static Window<LeagueMembership> emptyWindow() {
        return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private LeagueMembership requireActive(Long leagueId, Long userId) {
        return membershipRepository
                .findByLeagueIdAndUserIdAndDepartedAtIsNull(leagueId, userId)
                .orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private void requireNotSoleAdmin(Long leagueId) {
        if (membershipRepository.countByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, LeagueRole.ADMIN) <= 1) {
            throw new LastAdminException("League", leagueId);
        }
    }

    private Map<String, PermissionAttribute> membershipAttributes(Long userId, League league) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put("userId", PermissionAttribute.stringValue(userId.toString()));
        return attrs;
    }

    private PermissionResource membershipResource(LeagueMembership member, League league) {
        return PermissionResource.builder()
                .kind(MEMBERSHIP_RESOURCE_KIND)
                .id(member.getId().toString())
                .attributes(membershipAttributes(member.getUserId(), league))
                .build();
    }

    /**
     * Resource for the {@code add} action — no membership row exists yet, so there is no id. Carries
     * {@code leagueId} + {@code organizationId} so the {@code league_admin} derived role resolves.
     */
    private PermissionResource addMembershipResource(Long userId, League league) {
        return PermissionResource.builder()
                .kind(MEMBERSHIP_RESOURCE_KIND)
                .attributes(membershipAttributes(userId, league))
                .build();
    }
}
