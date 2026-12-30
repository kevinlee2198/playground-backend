package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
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
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    SeriesAccess(
            GameSeriesRepository gameSeriesRepository,
            LeaguePermissionContext permissionContext,
            OwnerArchiveGate ownerArchiveGate) {
        this.gameSeriesRepository = gameSeriesRepository;
        this.permissionContext = permissionContext;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    GameSeries lockAsAdminOfActiveGroup(Long seriesId, PlaygroundResourceAction action, PlaygroundPrincipal principal) {
        Long groupId = gameSeriesRepository
                .findGroupIdById(seriesId)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
        PermissionResource resource = GameSeriesServiceImpl.resource(groupId, seriesId);
        if (!permissionContext.isAllowed(principal, resource, action)) {
            if (!permissionContext.isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
                throw new GameSeriesNotFoundException(seriesId);
            }
            throw new InsufficientGroupRoleException(groupId, "GROUP_ADMIN");
        }
        ownerArchiveGate.requireNotArchived(OwnerType.GROUP, groupId);
        return gameSeriesRepository
                .findByIdForUpdate(seriesId)
                .orElseThrow(() -> new GameSeriesNotFoundException(seriesId));
    }
}
