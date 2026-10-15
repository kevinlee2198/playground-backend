package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Auth-then-lock for every series-scoped write (PR 10 spec §2.4, §3.5): a scalar read of the
 * series' group id feeds the Cerbos check, and only on allow is the series row locked. Nothing is
 * managed before the {@code FOR UPDATE} read, so it waits on a concurrent writer instead of
 * surfacing an optimistic-lock failure (PR 9 follow-up).
 */
@Component
class SeriesAccess {

    private final GameSeriesRepository gameSeriesRepository;
    private final LeaguePermissionContext permissionContext;
    private final GroupMembershipRepository membershipRepository;

    @Autowired
    SeriesAccess(
            GameSeriesRepository gameSeriesRepository,
            LeaguePermissionContext permissionContext,
            GroupMembershipRepository membershipRepository) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.permissionContext = permissionContext;
        this.membershipRepository = membershipRepository;
    }

    /** Member-level action: any denial can only be a non-member, answered as not-found. */
    GameSeries lockAsMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = requireGroupId(seriesId);
        if (!permissionContext.isAllowed(principal, GameSeriesServiceImpl.resource(groupId, seriesId), action)) {
            throw new GameSeriesNotFoundException(seriesId);
        }
        return lock(seriesId);
    }

    /**
     * {@link #lockAsMember} plus a membership re-check under the lock (§3.1): closes the race where
     * a member authorizes, waits on the series lock held by their own removal, and writes after the
     * departure cleanup. RSVP writes use this; materialization does not need it.
     */
    GameSeries lockAsActiveMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        GameSeries series = lockAsMember(seriesId, action, principal);
        if (membershipRepository
                .findByGroupIdAndUserIdAndDepartedAtIsNull(series.getGroupId(), principal.id())
                .isEmpty()) {
            throw new GameSeriesNotFoundException(seriesId);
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
