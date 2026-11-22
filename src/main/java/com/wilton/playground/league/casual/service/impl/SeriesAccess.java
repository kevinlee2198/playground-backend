package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Auth-then-lock for every series-scoped write (PR 10 spec §2.4, §3.5): a scalar read of the
 * series' group id feeds the Cerbos check, and only on allow is the series row locked. Nothing is
 * managed before the {@code FOR UPDATE} read, so it waits on a concurrent writer instead of
 * surfacing an optimistic-lock failure (PR 9 follow-up).
 *
 * <p>The two "of active group" variants take the group's share lock before the series lock, for the paths that then
 * call core game writes (which lock the game's parent too): group → series, the order archiveGroup takes.
 */
@Component
class SeriesAccess {

    private final GameSeriesRepository gameSeriesRepository;
    private final LeaguePermissionContext permissionContext;
    private final GroupMembershipRepository membershipRepository;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    SeriesAccess(
            GameSeriesRepository gameSeriesRepository,
            LeaguePermissionContext permissionContext,
            GroupMembershipRepository membershipRepository,
            OwnerArchiveGate ownerArchiveGate) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.permissionContext = permissionContext;
        this.membershipRepository = membershipRepository;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    /** Member-level action: any denial can only be a non-member, answered as not-found. */
    GameSeries lockAsMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        authorizeMember(seriesId, action, principal);
        return lock(seriesId);
    }

    /**
     * {@link #lockAsMember} with the group's share lock between the check and the series lock: throws {@link
     * GroupArchivedException} when the group is archived, before the series is locked.
     */
    GameSeries lockAsMemberOfActiveGroup(
            Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = authorizeMember(seriesId, action, principal);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId);
        return lock(seriesId);
    }

    /**
     * {@link #lockAsMember} plus a membership re-check under the lock (§3.1): closes the race where
     * a member authorizes, waits on the series lock held by their own removal, and writes after the
     * departure cleanup. RSVP writes use this; materialization does not need it.
     */
    GameSeries lockAsActiveMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        return requireActiveMember(lockAsMember(seriesId, action, principal), principal);
    }

    /** {@link #lockAsActiveMember} with {@link #lockAsMemberOfActiveGroup}'s group lock. */
    GameSeries lockAsActiveMemberOfActiveGroup(
            Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        return requireActiveMember(lockAsMemberOfActiveGroup(seriesId, action, principal), principal);
    }

    private Long authorizeMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = requireGroupId(seriesId);
        if (!permissionContext.isAllowed(principal, GameSeriesServiceImpl.resource(groupId, seriesId), action)) {
            throw new GameSeriesNotFoundException(seriesId);
        }
        return groupId;
    }

    private GameSeries requireActiveMember(GameSeries series, PlaygroundPrincipal principal) {
        if (membershipRepository
                .findByGroupIdAndUserIdAndDepartedAtIsNull(series.getGroupId(), principal.id())
                .isEmpty()) {
            throw new GameSeriesNotFoundException(series.getId());
        }
        return series;
    }

    /**
     * Admin-level action: a non-member (cannot even read the series) gets not-found — no series-id
     * enumeration; a member gets {@link InsufficientGroupRoleException}.
     */
    GameSeries lockAsAdmin(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = requireGroupId(seriesId);
        PermissionResource resource = GameSeriesServiceImpl.resource(groupId, seriesId);
        if (!permissionContext.isAllowed(principal, resource, action)) {
            if (!permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
                throw new GameSeriesNotFoundException(seriesId);
            }
            throw new InsufficientGroupRoleException(groupId, "GROUP_ADMIN");
        }
        return lock(seriesId);
    }

    private Long requireGroupId(Long seriesId) {
        return gameSeriesRepository
                .findGroupIdById(seriesId)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
    }

    private GameSeries lock(Long seriesId) {
        return gameSeriesRepository
                .findByIdForUpdate(seriesId)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
    }
}
