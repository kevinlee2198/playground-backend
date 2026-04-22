package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent.MembershipAdded;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent.RoleChange;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.LeagueMembershipService;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.shared.api.LeagueMembershipFacade;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeagueMembershipServiceImpl implements LeagueMembershipService, LeagueMembershipFacade {

    private static final Logger log = LoggerFactory.getLogger(LeagueMembershipServiceImpl.class);

    static final String MEMBERSHIP_RESOURCE_KIND = "league_membership";

    private final LeagueMembershipRepository membershipRepository;
    private final LeagueRepository leagueRepository;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public LeagueMembershipServiceImpl(
            LeagueMembershipRepository membershipRepository,
            LeagueRepository leagueRepository,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher) {
        this.membershipRepository = membershipRepository;
        this.leagueRepository = leagueRepository;
        this.permissionContext = permissionContext;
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
                leagueId, List.of(new MembershipAdded(userId, role)), List.of(), List.of()));
        log.debug("Membership added: league={}, user={}, role={}", leagueId, userId, role);
        return saved;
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
        eventPublisher.publishEvent(new LeagueMembershipChangedEvent(leagueId, List.of(), List.of(userId), List.of()));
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
        eventPublisher.publishEvent(
                new LeagueMembershipChangedEvent(leagueId, List.of(), List.of(principal.id()), List.of()));
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<LeagueMembership> findActiveByLeague(Long leagueId) {
        return membershipRepository.findByLeagueIdAndDepartedAtIsNull(leagueId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LeagueMembership> findActive(Long leagueId, Long userId) {
        return membershipRepository.findByLeagueIdAndUserIdAndDepartedAtIsNull(leagueId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<LeagueMembership> findMembers(
            Long leagueId, LeagueRole role, MembershipState state, Scrollable scrollable) {
        if (state == MembershipState.DEPARTED) {
            return membershipRepository.findByLeagueIdAndDepartedAtIsNotNull(
                    leagueId, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        if (role != null) {
            return membershipRepository.findByLeagueIdAndRoleAndDepartedAtIsNull(
                    leagueId, role, scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return membershipRepository.findByLeagueIdAndDepartedAtIsNull(
                leagueId, scrollable.position(), scrollable.limit(), scrollable.sort());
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
                leagueId, List.of(), List.of(), List.of(new RoleChange(userId, newRole))));
        return saved;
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

    private PermissionResource membershipResource(LeagueMembership member, League league) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put("userId", PermissionAttribute.stringValue(member.getUserId().toString()));
        return PermissionResource.builder()
                .kind(MEMBERSHIP_RESOURCE_KIND)
                .id(member.getId().toString())
                .attributes(attrs)
                .build();
    }
}
