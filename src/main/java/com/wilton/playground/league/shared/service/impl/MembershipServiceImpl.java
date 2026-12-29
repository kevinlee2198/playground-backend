package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.domain.Person;
import com.wilton.playground.user.service.PersonService;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class MembershipServiceImpl implements MembershipService {

    private static final Logger log = LoggerFactory.getLogger(MembershipServiceImpl.class);

    private final MembershipRepository membershipRepository;
    private final CommunityRepository communityRepository;
    private final LeagueRepository leagueRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final PersonService personService;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transaction;

    @Autowired
    MembershipServiceImpl(
            MembershipRepository membershipRepository,
            CommunityRepository communityRepository,
            LeagueRepository leagueRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository leagueTeamRepository,
            PersonService personService,
            Communities communities,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager) {
        this.membershipRepository = membershipRepository;
        this.communityRepository = communityRepository;
        this.leagueRepository = leagueRepository;
        this.seasonRepository = seasonRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.personService = personService;
        this.communities = communities;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public Membership join(CommunityKind kind, Long communityId, Long userId, MembershipRole role, Long invitedById) {
        return join(locked(kind, communityId), userId, role, invitedById);
    }

    @Override
    @Transactional
    public Membership add(
            CommunityKind kind, Long communityId, Long userId, MembershipRole role, PlaygroundPrincipal principal) {
        Community community = lockedReadable(kind, communityId, principal);
        permissionContext.assertAllowed(
                principal, membershipResource(community, null, userId), PlaygroundResourceAction.ADD);
        Membership membership = join(community, userId, role, principal.id());
        forgetOwnRoles(userId, principal);
        return membership;
    }

    @Override
    @Transactional
    public Membership changeRole(
            CommunityKind kind, Long communityId, Long userId, MembershipRole role, PlaygroundPrincipal principal) {
        Community community = lockedReadable(kind, communityId, principal);
        Membership membership = requireActive(community, userId);
        permissionContext.assertAllowed(
                principal,
                membershipResource(community, membership.getId(), userId),
                role == MembershipRole.ADMIN ? PlaygroundResourceAction.PROMOTE : PlaygroundResourceAction.DEMOTE);
        MembershipRole before = membership.getRole();
        if (before == role) {
            return membership;
        }
        requireRoleOf(kind, role);
        requireNotTheOnlyAdmin(community, membership);
        membership.setRole(role);
        Membership saved = membershipRepository.save(membership);
        eventPublisher.publishEvent(new MembershipChanged(kind, communityId, userId, before, role, principal.id()));
        forgetOwnRoles(userId, principal);
        return saved;
    }

    @Override
    @Transactional
    public Membership remove(CommunityKind kind, Long communityId, Long userId, PlaygroundPrincipal principal) {
        Community community = lockedReadable(kind, communityId, principal);
        Membership membership = requireActive(community, userId);
        permissionContext.assertAllowed(
                principal, membershipResource(community, membership.getId(), userId), PlaygroundResourceAction.REMOVE);
        requireNotTheOnlyAdmin(community, membership);
        Membership ended = end(community, membership, MembershipEndReason.REMOVED, principal.id());
        forgetOwnRoles(userId, principal);
        return ended;
    }

    @Override
    @Transactional
    public Membership leave(CommunityKind kind, Long communityId, PlaygroundPrincipal principal) {
        Community community = locked(kind, communityId);
        Membership membership = requireActive(community, principal.id());
        permissionContext.assertAllowed(
                principal,
                membershipResource(community, membership.getId(), principal.id()),
                PlaygroundResourceAction.LEAVE);
        requireNotTheOnlyAdmin(community, membership);
        Membership ended = end(community, membership, null, principal.id());
        forgetOwnRoles(principal.id(), principal);
        return ended;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public void endAllMemberships(Long personId) {
        for (Long communityId : membershipRepository.findCommunityIdsByPersonId(personId)) {
            transaction.executeWithoutResult(_ -> {
                Community community = communityRepository.findById(communityId).orElseThrow();
                communities.lock(community);
                membershipRepository
                        .findByCommunityIdAndPerson_IdAndEndedAtIsNull(communityId, personId)
                        .ifPresent(membership -> end(community, membership, null, membership.getUserId()));
            });
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Membership> findMembers(
            CommunityKind kind,
            Long communityId,
            MembershipRole role,
            MembershipState state,
            Scrollable scrollable,
            PlaygroundPrincipal principal) {
        Optional<Community> community =
                communityRepository.findById(communityId).filter(found -> found.getKind() == kind);
        if (community.isEmpty() || !mayList(community.get(), state, principal)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        if (state == MembershipState.DEPARTED) {
            return membershipRepository.findByCommunityIdAndEndedAtIsNotNull(
                    communityId, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        if (role != null) {
            return membershipRepository.findByCommunityIdAndRoleAndEndedAtIsNull(
                    communityId, role, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return membershipRepository.findByCommunityIdAndEndedAtIsNull(
                communityId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    private boolean mayList(Community community, MembershipState state, PlaygroundPrincipal principal) {
        return switch (community.getKind()) {
            case LEAGUE ->
                state == MembershipState.DEPARTED
                        ? !departedVisibleLeagueIds(Set.of(community.getId()), principal)
                                .isEmpty()
                        : isListAllowed(community, principal);
            case GROUP -> isListAllowed(community, principal);
            case ORGANIZATION -> state == MembershipState.ACTIVE;
        };
    }

    private boolean isListAllowed(Community community, PlaygroundPrincipal principal) {
        return principal != null
                && permissionContext.isAllowed(
                        principal, membershipResource(community, null, null), PlaygroundResourceAction.LIST);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> departedVisibleLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        if (principal == null || leagueIds.isEmpty()) {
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
    public Map<Long, Membership> findActive(Collection<Long> communityIds, Long userId) {
        if (communityIds.isEmpty()) {
            return Map.of();
        }
        return membershipRepository.findByCommunityIdInAndPerson_UserIdAndEndedAtIsNull(communityIds, userId).stream()
                .collect(Collectors.toMap(Membership::getCommunityId, Function.identity()));
    }

    private Membership join(Community community, Long userId, MembershipRole role, Long invitedById) {
        Long communityId = community.getId();
        requireRoleOf(community.getKind(), role);
        if (community.isArchived()) {
            throw switch (community.getKind()) {
                case LEAGUE -> new LeagueArchivedException(communityId);
                case GROUP -> new GroupArchivedException(communityId);
                case ORGANIZATION -> new OrganizationArchivedException(communityId);
            };
        }
        Optional<Membership> active =
                membershipRepository.findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(communityId, userId);
        if (active.isPresent()) {
            return active.get();
        }
        Person person = personService.getOwnPersons(List.of(userId)).getFirst();
        Membership saved =
                membershipRepository.save(new Membership(communityId, person, role, invitedById, Instant.now()));
        eventPublisher.publishEvent(
                new MembershipChanged(community.getKind(), communityId, userId, null, role, invitedById));
        log.debug("User {} joined community {} as {}", userId, communityId, role);
        return saved;
    }

    private Membership end(Community community, Membership membership, MembershipEndReason reason, Long actorUserId) {
        membership.end(Instant.now(), reason);
        Membership saved = membershipRepository.save(membership);
        if (community.getKind() == CommunityKind.LEAGUE) {
            clearCaptaincy(community.getId(), membership.getUserId());
        }
        eventPublisher.publishEvent(new MembershipChanged(
                community.getKind(),
                community.getId(),
                membership.getUserId(),
                membership.getRole(),
                null,
                actorUserId));
        return saved;
    }

    /** Load-and-save rather than a bulk UPDATE because {@code LeagueTeam} is {@code @Version}ed. */
    private void clearCaptaincy(Long leagueId, Long userId) {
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
    }

    private Community lockedReadable(CommunityKind kind, Long communityId, PlaygroundPrincipal principal) {
        Community community = locked(kind, communityId);
        switch (kind) {
            case LEAGUE ->
                permissionContext.requireReadable(
                        principal,
                        permissionContext.leagueResource((League) community),
                        () -> notFound(kind, communityId));
            case GROUP ->
                permissionContext.requireReadable(
                        principal,
                        PermissionResource.builder()
                                .kind(ResourceKinds.GROUP)
                                .id(communityId.toString())
                                .attributes(permissionContext.ownerAttributes(OwnerType.GROUP, communityId))
                                .build(),
                        () -> notFound(kind, communityId));
            case ORGANIZATION -> {}
        }
        return community;
    }

    private Community locked(CommunityKind kind, Long communityId) {
        Community community = communityRepository
                .findById(communityId)
                .filter(found -> found.getKind() == kind)
                .orElseThrow(() -> notFound(kind, communityId));
        communities.lock(community);
        return community;
    }

    private Membership requireActive(Community community, Long userId) {
        return membershipRepository
                .findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(community.getId(), userId)
                .orElseThrow(() -> notFound(community.getKind(), community.getId()));
    }

    private void requireNotTheOnlyAdmin(Community community, Membership membership) {
        if (membership.getRole() != MembershipRole.ADMIN || isRunByAnOrganization(community)) {
            return;
        }
        if (membershipRepository.countByCommunityIdAndRoleAndEndedAtIsNull(community.getId(), MembershipRole.ADMIN)
                <= 1) {
            throw new LastAdminException(
                    switch (community.getKind()) {
                        case LEAGUE -> "League";
                        case GROUP -> "Group";
                        case ORGANIZATION -> "Organization";
                    },
                    community.getId());
        }
    }

    private static boolean isRunByAnOrganization(Community community) {
        return community instanceof League league && league.getOrganizationId() != null;
    }

    private static void requireRoleOf(CommunityKind kind, MembershipRole role) {
        if (kind == CommunityKind.ORGANIZATION && role != MembershipRole.ADMIN) {
            throw new IllegalArgumentException("An organization has administrators only");
        }
    }

    private static RuntimeException notFound(CommunityKind kind, Long communityId) {
        return switch (kind) {
            case LEAGUE -> new LeagueNotFoundException(communityId);
            case GROUP -> new GroupNotFoundException(communityId);
            case ORGANIZATION -> new OrganizationNotFoundException(communityId);
        };
    }

    private static void forgetOwnRoles(Long userId, PlaygroundPrincipal principal) {
        if (userId.equals(principal.id())) {
            principal.attributes().clear();
        }
    }

    private static PermissionResource membershipResource(Community community, Long membershipId, Long userId) {
        Long communityId = community.getId();
        Map<String, PermissionAttribute> attributes = new HashMap<>(
                switch (community.getKind()) {
                    case LEAGUE ->
                        LeaguePermissionContext.leagueAttributes(communityId, ((League) community).getOrganizationId());
                    case GROUP -> Map.of("groupId", PermissionAttribute.stringValue(communityId.toString()));
                    case ORGANIZATION ->
                        Map.of("organizationId", PermissionAttribute.stringValue(communityId.toString()));
                });
        if (userId != null) {
            attributes.put("userId", PermissionAttribute.stringValue(userId.toString()));
        }
        return PermissionResource.builder()
                .kind(
                        switch (community.getKind()) {
                            case LEAGUE -> ResourceKinds.LEAGUE_MEMBERSHIP;
                            case GROUP -> ResourceKinds.GROUP_MEMBERSHIP;
                            case ORGANIZATION -> ResourceKinds.ORGANIZATION_ADMIN;
                        })
                .id(membershipId == null ? null : membershipId.toString())
                .attributes(attributes)
                .build();
    }
}
