package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameDepartures;
import com.wilton.playground.league.casual.service.SeriesRegulars;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.service.TeamPlaces;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.event.MembershipChanged;
import com.wilton.playground.league.shared.event.NameTaken;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.MemberAction;
import com.wilton.playground.league.shared.service.MemberQuestion;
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
    private final InvitationRepository invitationRepository;
    private final LeagueTeamPlayerRepository teamPlayerRepository;
    private final PersonService personService;
    private final Communities communities;
    private final LeaguePermissionContext permissionContext;
    private final SeriesRegulars seriesRegulars;
    private final GameDepartures gameDepartures;
    private final TeamPlaces teamPlaces;
    private final GameCommands gameCommands;
    private final CommunityActions communityActions;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transaction;

    @Autowired
    MembershipServiceImpl(
            MembershipRepository membershipRepository,
            InvitationRepository invitationRepository,
            LeagueTeamPlayerRepository teamPlayerRepository,
            PersonService personService,
            Communities communities,
            LeaguePermissionContext permissionContext,
            SeriesRegulars seriesRegulars,
            GameDepartures gameDepartures,
            TeamPlaces teamPlaces,
            GameCommands gameCommands,
            CommunityActions communityActions,
            ApplicationEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager) {
        this.membershipRepository = membershipRepository;
        this.invitationRepository = invitationRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.personService = personService;
        this.communities = communities;
        this.permissionContext = permissionContext;
        this.seriesRegulars = seriesRegulars;
        this.gameDepartures = gameDepartures;
        this.teamPlaces = teamPlaces;
        this.gameCommands = gameCommands;
        this.communityActions = communityActions;
        this.eventPublisher = eventPublisher;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public Membership join(CommunityKind kind, Long communityId, Long userId, MembershipRole role, Long actorUserId) {
        Community community = communities.lock(kind, communityId);
        if (!isRoleOf(kind, role)) {
            throw new IllegalArgumentException("There is no " + role + " in a community of kind " + kind);
        }
        Communities.requireNotArchived(community);
        Optional<Membership> active =
                membershipRepository.findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(communityId, userId);
        if (active.isPresent()) {
            return active.get();
        }
        Person person = personService.getOwnPersons(List.of(userId)).getFirst();
        Instant now = Instant.now();
        Membership saved = membershipRepository.save(new Membership(communityId, person, role, now));
        invitationRepository
                .findByCommunityIdAndInviteeUserIdAndStatus(communityId, userId, InvitationStatus.SENT)
                .ifPresent(invitation -> {
                    invitation.accept(now);
                    invitationRepository.save(invitation);
                });
        eventPublisher.publishEvent(new MembershipChanged(kind, communityId, userId, null, role, actorUserId));
        log.debug("User {} joined community {} as {}", userId, communityId, role);
        return saved;
    }

    @Override
    @Transactional
    public Membership addTypedName(
            CommunityKind kind, Long communityId, String name, UUID requestId, PlaygroundPrincipal principal) {
        Community community = communities.lock(kind, communityId);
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
        Communities.requireNotArchived(community);
        return createTypedNameUnchecked(communityId, name, requestId, principal.id());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Membership createTypedNameUnchecked(Long communityId, String name, UUID requestId, Long actorUserId) {
        Person person = personService.addMember(name, actorUserId);
        return membershipRepository.save(Membership.ofTypedName(communityId, person, Instant.now(), requestId));
    }

    @Override
    @Transactional
    public Membership rename(Long membershipId, String name, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(membershipId, principal);
        Membership membership = activeMembership(membershipId);
        Set<Long> teamIds = teamPlayerRepository.findTeamIdsByPersonId(
                membership.getPerson().getId());
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.membershipResource(membership, teamIds),
                PlaygroundResourceAction.UPDATE);
        if (membership.getUserId() != null) {
            throw new InvalidRequestException();
        }
        Communities.requireNotArchived(community);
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
        requireNotTheOnlyAdmin(community, membership);
        Membership ended = end(community, membership, MembershipEndReason.REMOVED, principal.id());
        forgetOwnRoles(membership.getUserId(), principal);
        return ended;
    }

    @Override
    @Transactional
    public Membership claim(Long membershipId, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(membershipId, principal);
        Optional<Membership> taken = takenName(membershipId);
        if (taken.isPresent() && principal.id().equals(taken.get().getUserId())) {
            return taken.get();
        }
        Membership membership = activeMembership(membershipId);
        requireAllowed(membership, PlaygroundResourceAction.CLAIM, principal);
        Communities.requireNotArchived(community);
        if (membership.getUserId() != null
                || !membershipRepository.existsByCommunityIdAndPerson_UserIdAndEndedAtIsNull(
                        community.getId(), principal.id())) {
            throw new WrongStateException();
        }
        Person typedName = membership.getPerson();
        Person account = personService.getOwnPersons(List.of(principal.id())).getFirst();
        Instant now = Instant.now();
        Set<Long> teamIds = community.getKind() == CommunityKind.LEAGUE
                ? teamPlaces.passToAccount(community.getId(), typedName, account, now)
                : Set.of();
        gameCommands.sameAccount(typedName, account);
        personService.giveTypedName(typedName, principal.id());
        membership.end(now, MembershipEndReason.CLAIMED);
        Membership saved = membershipRepository.save(membership);
        forgetOwnRoles(principal.id(), principal);
        eventPublisher.publishEvent(new NameTaken(community.getId(), membershipId, teamIds, principal.id()));
        log.debug("User {} took the name of member {}", principal.id(), membershipId);
        return saved;
    }

    @Override
    @Transactional
    public Membership release(Long membershipId, PlaygroundPrincipal principal) {
        Community community = lockedCommunityOf(membershipId, principal);
        Optional<Membership> taken = takenName(membershipId);
        Membership membership = taken.orElseGet(() -> activeMembership(membershipId));
        Person typedName = membership.getPerson();
        permissionContext.assertAllowed(
                principal,
                LeaguePermissionContext.membershipResource(
                        membership, teamPlayerRepository.findTeamIdsByPersonId(typedName.getId())),
                PlaygroundResourceAction.RELEASE);
        if (taken.isEmpty()) {
            if (membership.getUserId() != null) {
                throw new WrongStateException();
            }
            return membership;
        }
        Communities.requireNotArchived(community);
        Long userId = membership.getUserId();
        personService.takeTypedNameBack(typedName);
        membership.resume();
        Membership saved = membershipRepository.save(membership);
        teamPlaces.returnToTypedName(typedName);
        gameCommands.personLooksDifferent(typedName);
        forgetOwnRoles(userId, principal);
        log.debug("User {} gave back the name of member {}", principal.id(), membershipId);
        return saved;
    }

    private Optional<Membership> takenName(Long membershipId) {
        return membershipRepository.findTakenNames(Set.of(membershipId)).stream()
                .findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Membership> findNamesToGiveBack(
            Collection<Long> communityIds, Collection<Long> userIds, PlaygroundPrincipal principal) {
        List<Membership> taken =
                userIds.isEmpty() ? List.of() : membershipRepository.findTakenNames(communityIds, userIds);
        if (taken.isEmpty()) {
            return taken;
        }
        Map<MemberQuestion, Boolean> can = communityActions.canOnMembers(
                taken.stream().map(MembershipServiceImpl::toRelease).collect(Collectors.toSet()), principal);
        return taken.stream().filter(name -> can.get(toRelease(name))).toList();
    }

    private static MemberQuestion toRelease(Membership takenName) {
        return new MemberQuestion(takenName.getId(), MemberAction.RELEASE);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Membership> findReadableNames(Collection<Long> membershipIds, PlaygroundPrincipal principal) {
        List<Membership> names = membershipRepository.findActiveAndTakenNames(membershipIds);
        Set<Long> readable =
                findReadableLists(names.stream().map(Membership::getCommunityId).toList(), principal);
        return names.stream()
                .filter(name -> readable.contains(name.getCommunityId()))
                .collect(Collectors.toMap(Membership::getId, Function.identity()));
    }

    @Override
    @Transactional
    public Membership leave(CommunityKind kind, Long communityId, PlaygroundPrincipal principal) {
        Community community = communities.lock(kind, communityId);
        Membership membership = membershipRepository
                .findByCommunityIdAndPerson_UserIdAndEndedAtIsNull(communityId, principal.id())
                .orElseThrow(() -> Communities.notFound(kind, communityId));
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
                Community community = communities.lock(communityId);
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
                : membershipRepository.findActiveOfSamePersons(communityIds, personIds);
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

    private Membership end(Community community, Membership membership, MembershipEndReason reason, Long actorUserId) {
        Long userId = membership.getUserId();
        if (community.getKind() == CommunityKind.GROUP) {
            if (userId == null) {
                gameDepartures.takeTypedNameOffGamesOfGroup(
                        community.getId(), membership.getPerson().getId(), actorUserId);
            } else {
                seriesRegulars.leaveGroup(community.getId(), userId);
            }
        }
        Instant now = Instant.now();
        membership.end(now, reason);
        Membership saved = membershipRepository.save(membership);
        if (community.getKind() == CommunityKind.LEAGUE) {
            teamPlaces.leaveLeague(community.getId(), membership.getPerson(), now, actorUserId);
        }
        if (userId != null) {
            eventPublisher.publishEvent(new MembershipChanged(
                    community.getKind(), community.getId(), userId, membership.getRole(), null, actorUserId));
        }
        return saved;
    }

    private Community lockedCommunityOf(Long membershipId, PlaygroundPrincipal principal) {
        Community community = membershipRepository
                .findCommunityIdById(membershipId)
                .map(communities::lock)
                .orElseThrow(() -> memberNotFound(membershipId));
        permissionContext.requireReadable(
                principal,
                permissionContext.communityResource(community),
                () -> Communities.notFound(community.getKind(), community.getId()));
        return community;
    }

    private Membership activeMembership(Long membershipId) {
        return membershipRepository
                .findByIdAndEndedAtIsNull(membershipId)
                .orElseThrow(() -> memberNotFound(membershipId));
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

    private static void forgetOwnRoles(Long userId, PlaygroundPrincipal principal) {
        if (principal.id().equals(userId)) {
            principal.attributes().clear();
        }
    }
}
