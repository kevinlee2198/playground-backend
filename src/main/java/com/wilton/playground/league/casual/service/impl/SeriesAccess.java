package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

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

    GameSeries lockAsMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        authorizeMember(seriesId, action, principal);
        return lock(seriesId);
    }

    GameSeries lockAsMemberOfActiveGroup(
            Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = authorizeMember(seriesId, action, principal);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId);
        return lock(seriesId);
    }

    GameSeries lockAsActiveMember(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        return requireActiveMember(lockAsMember(seriesId, action, principal), principal);
    }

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

    GameSeries lockAsAdmin(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = authorizeAdmin(seriesId, action, principal);
        ownerArchiveGate.lockArchived(OwnerType.GROUP, groupId);
        return lock(seriesId);
    }

    GameSeries lockAsAdminOfActiveGroup(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = authorizeAdmin(seriesId, action, principal);
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId);
        return lock(seriesId);
    }

    private Long authorizeAdmin(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = requireGroupId(seriesId);
        PermissionResource resource = GameSeriesServiceImpl.resource(groupId, seriesId);
        if (!permissionContext.isAllowed(principal, resource, action)) {
            if (!permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
                throw new GameSeriesNotFoundException(seriesId);
            }
            throw new InsufficientGroupRoleException(groupId, "GROUP_ADMIN");
        }
        return groupId;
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
