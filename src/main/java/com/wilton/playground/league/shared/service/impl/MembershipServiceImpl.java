package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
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
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Service
class MembershipServiceImpl implements MembershipService {

    private static final Logger log = LoggerFactory.getLogger(MembershipServiceImpl.class);

    private final MembershipRepository membershipRepository;
    private final CommunityRepository communityRepository;
    private final SeasonRepository seasonRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeagueTeamRosterRepository rosterRepository;
    private final PersonService personService;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transaction;

    @Autowired
    MembershipServiceImpl(
            MembershipRepository membershipRepository,
            CommunityRepository communityRepository,
            SeasonRepository seasonRepository,
            LeagueTeamRepository leagueTeamRepository,
            LeagueTeamRosterRepository rosterRepository,
            PersonService personService,
            Communities communities,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager) {
        this.membershipRepository = membershipRepository;
        this.communityRepository = communityRepository;
        this.seasonRepository = seasonRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.rosterRepository = rosterRepository;
        this.personService = personService;
        this.communities = communities;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public Membership join(CommunityKind kind, Long communityId, Long userId, MembershipRole role, Long actorUserId) {
        return join(locked(kind, communityId), userId, role, actorUserId);
    }

    @Override
    @Transactional
    public Membership addOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal) {
        Community organization = locked(CommunityKind.ORGANIZATION, organizationId);
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.membershipResource(organizationId, null, userId),
                PlaygroundResourceAction.ADD);
        Membership membership = join(organization, userId, MembershipRole.ADMIN, principal.id());
        forgetOwnRoles(userId, principal);
        return membership;
    }

    @Override
    @Transactional
    public Membership removeOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal) {
        Community organization = locked(CommunityKind.ORGANIZATION, organizationId);
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.membershipResource(organizationId, null, userId),
                PlaygroundResourceAction.REMOVE);
        return remove(organization, activeMembership(organization, userId), principal);
    }

    @Override
    @Transactional
    public Membership addTypedName(
            CommunityKind kind, Long communityId, String name, UUID requestId, PlaygroundPrincipal principal) {
        Community community = locked(kind, communityId);
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.membershipResource(communityId, null, null),
                PlaygroundResourceAction.ADD);
        if (kind == CommunityKind.ORGANIZATION) {
            throw new InvalidRequestException();
        }
        Optional<Membership> added = membershipRepository.findByCommunityIdAndRequestId(communityId, requestId);
        if (added.isPresent()) {
            return added.get();
        }
        requireNotArchived(community);
        Person person = personService.addMember(name, principal.id());
        return membershipRepository.save(Membership.ofTypedName(communityId, person, Instant.now(), requestId));
    }

    @Override
    @Transactional
    public Membership rename(Long membershipId, String name, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(membershipId, principal);
        Membership membership = activeMembership(membershipId);
        requireAllowed(membership, PlaygroundResourceAction.UPDATE, principal);
        if (membership.getUserId() != null) {
            throw new InvalidRequestException();
        }
        requireNotArchived(community);
        personService.rename(membership.getPerson(), name);
        return membership;
    }

    @Override
    @Transactional
    public Membership changeRole(Long membershipId, MembershipRole role, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(membershipId, principal);
        Membership membership = activeMembership(membershipId);
        requireAllowed(membership, PlaygroundResourceAction.CHANGE_ROLE, principal);
        MembershipRole before = membership.getRole();
        if (before == role) {
            return membership;
        }
        if (!isRoleOf(community.getKind(), role) || membership.getUserId() == null) {
            throw new InvalidRequestException();
        }
        requireNotTheOnlyAdmin(community, membership);
        membership.setRole(role);
        Membership saved = membershipRepository.save(membership);
        eventPublisher.publishEvent(new MembershipChanged(
                community.getKind(), community.getId(), membership.getUserId(), before, role, principal.id()));
        forgetOwnRoles(membership.getUserId(), principal);
        return saved;
    }

    @Override
    @Transactional
    public Membership remove(Long membershipId, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(membershipId, principal);
        Membership membership = activeMembership(membershipId);
        requireAllowed(membership, PlaygroundResourceAction.REMOVE, principal);
        return remove(community, membership, principal);
    }

    @Override
    @Transactional
    public Membership leave(CommunityKind kind, Long communityId, PlaygroundPrincipal principal) {
        Community community = locked(kind, communityId);
        Membership membership = activeMembership(community, principal.id());
        requireAllowed(membership, PlaygroundResourceAction.LEAVE, principal);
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
            Long communityId,
            MemberFilter filter,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks) {
        if (!permissionContext.isListAllowed(principal, ResourceKinds.MEMBERSHIP, communityId)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        Specification<Membership> wanted = MemberSpecifications.activeWithPersonIn(communityId);
        if (StringUtils.hasText(filter.nameContains())) {
            wanted = wanted.and(MemberSpecifications.shownAs(
                    filter.nameContains().strip(),
                    BlockedUserContext.orEmpty(viewersBlocks).getBlockedUserIds()));
        }
        if (filter.withoutTeamInSeasonId() != null) {
            wanted = wanted.and(MemberSpecifications.withoutTeamIn(filter.withoutTeamInSeasonId(), communityId));
        }
        return findPage(wanted, scrollable);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Membership> findMembersWithAccountExcept(Long communityId, Set<Long> userIds, Scrollable scrollable) {
        return findPage(
                MemberSpecifications.activeWithPersonIn(communityId)
                        .and(MemberSpecifications.withAccountExcept(userIds)),
                scrollable);
    }

    private Window<Membership> findPage(Specification<Membership> wanted, Scrollable scrollable) {
        return membershipRepository.findBy(
                wanted,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findReadableLists(Collection<Long> communityIds, PlaygroundPrincipal principal) {
        return communityIds.stream()
                .distinct()
                .filter(communityId ->
                        permissionContext.isListAllowed(principal, ResourceKinds.MEMBERSHIP, communityId))
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Membership> findActive(Collection<Long> communityIds, Collection<Long> personIds) {
        return communityIds.isEmpty() || personIds.isEmpty()
                ? List.of()
                : membershipRepository.findByCommunityIdInAndPerson_IdInAndEndedAtIsNull(communityIds, personIds);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean seesDeparted(Long leagueId, PlaygroundPrincipal principal) {
        if (principal == null) {
            return false;
        }
        ConcurrentMap<Long, Boolean> memo =
                principal.getAttribute(LeaguePrincipalAttributes.ATTR_DEPARTED_VISIBLE_LEAGUES, ConcurrentHashMap::new);
        return memo.computeIfAbsent(
                leagueId,
                id -> permissionContext.isAllowed(
                        principal,
                        LeaguePermissionContext.membershipResource(id, null, null),
                        PlaygroundResourceAction.LIST_DEPARTED));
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

    private Membership join(Community community, Long userId, MembershipRole role, Long actorUserId) {
        Long communityId = community.getId();
        if (!isRoleOf(community.getKind(), role)) {
            throw new IllegalArgumentException(
                    "There is no " + role + " in a community of kind " + community.getKind());
        }
        requireNotArchived(community);
        Optional<Membership> active =
                membershipRepository.findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(communityId, userId);
        if (active.isPresent()) {
            return active.get();
        }
        Person person = personService.getOwnPersons(List.of(userId)).getFirst();
        Membership saved = membershipRepository.save(new Membership(communityId, person, role, Instant.now()));
        eventPublisher.publishEvent(
                new MembershipChanged(community.getKind(), communityId, userId, null, role, actorUserId));
        log.debug("User {} joined community {} as {}", userId, communityId, role);
        return saved;
    }

    private Membership remove(Community community, Membership membership, PlaygroundPrincipal principal) {
        requireNotTheOnlyAdmin(community, membership);
        Membership ended = end(community, membership, MembershipEndReason.REMOVED, principal.id());
        forgetOwnRoles(membership.getUserId(), principal);
        return ended;
    }

    private Membership end(Community community, Membership membership, MembershipEndReason reason, Long actorUserId) {
        Instant now = Instant.now();
        membership.end(now, reason);
        Membership saved = membershipRepository.save(membership);
        Long userId = membership.getUserId();
        if (community.getKind() == CommunityKind.LEAGUE) {
            endTeamPlaces(community.getId(), membership.getPerson().getId(), now);
            if (userId != null) {
                clearCaptaincy(community.getId(), userId);
            }
        }
        if (userId != null) {
            eventPublisher.publishEvent(new MembershipChanged(
                    community.getKind(), community.getId(), userId, membership.getRole(), null, actorUserId));
        }
        return saved;
    }

    private void endTeamPlaces(Long leagueId, Long personId, Instant now) {
        List<LeagueTeamRoster> places = rosterRepository.findActiveInLeague(personId, leagueId);
        for (LeagueTeamRoster place : places) {
            place.setRemovedAt(now);
        }
        rosterRepository.saveAll(places);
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

    private Community lockedCommunityOf(Long membershipId, PlaygroundPrincipal principal) {
        Community community = membershipRepository
                .findCommunityIdById(membershipId)
                .flatMap(communityRepository::findById)
                .orElseThrow(() -> memberNotFound(membershipId));
        communities.lock(community);
        permissionContext.requireReadable(
                principal,
                permissionContext.communityResource(community),
                () -> notFound(community.getKind(), community.getId()));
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

    private Membership activeMembership(Long membershipId) {
        return membershipRepository
                .findByIdAndEndedAtIsNull(membershipId)
                .orElseThrow(() -> memberNotFound(membershipId));
    }

    private Membership activeMembership(Community community, Long userId) {
        return membershipRepository
                .findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(community.getId(), userId)
                .orElseThrow(() -> notFound(community.getKind(), community.getId()));
    }

    private void requireAllowed(Membership membership, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        permissionContext.assertAllowed(principal, LeaguePermissionContext.membershipResource(membership), action);
    }

    private void requireNotTheOnlyAdmin(Community community, Membership membership) {
        if (membership.getRole() == MembershipRole.ADMIN
                && !membershipRepository
                        .findCommunityIdsWithOneAdmin(Set.of(community.getId()))
                        .isEmpty()) {
            throw new LastAdminException(
                    switch (community.getKind()) {
                        case LEAGUE -> "League";
                        case GROUP -> "Group";
                        case ORGANIZATION -> "Organization";
                    },
                    community.getId());
        }
    }

    private static void requireNotArchived(Community community) {
        if (community.isArchived()) {
            throw switch (community.getKind()) {
                case LEAGUE -> new LeagueArchivedException(community.getId());
                case GROUP -> new GroupArchivedException(community.getId());
                case ORGANIZATION -> new OrganizationArchivedException(community.getId());
            };
        }
    }

    private static boolean isRoleOf(CommunityKind kind, MembershipRole role) {
        return switch (role) {
            case ADMIN -> true;
            case SCOREKEEPER -> kind == CommunityKind.LEAGUE;
            case MEMBER -> kind != CommunityKind.ORGANIZATION;
        };
    }

    private static RuntimeException memberNotFound(Long membershipId) {
        return new ResourceNotFoundException("Member", "id", membershipId);
    }

    private static RuntimeException notFound(CommunityKind kind, Long communityId) {
        return switch (kind) {
            case LEAGUE -> new LeagueNotFoundException(communityId);
            case GROUP -> new GroupNotFoundException(communityId);
            case ORGANIZATION -> new OrganizationNotFoundException(communityId);
        };
    }

    private static void forgetOwnRoles(Long userId, PlaygroundPrincipal principal) {
        if (principal.id().equals(userId)) {
            principal.attributes().clear();
        }
    }
}
