package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;

final class RosterResources {

    static final String GAME_SIDE = "game_side";

    private RosterResources() {}

    static ResourceAttributeEnricher side(
            GameAuthScope scope,
            GameOwnership ownership,
            GameInvitees invitees,
            List<Long> memberUserIds,
            Long targetUserId) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.gameSideContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        scope.visibility(),
                        memberUserIds,
                        invitees.pendingInviteeIds(),
                        invitees.acceptedInviteeIds(),
                        scope.status().name(),
                        targetUserId,
                        scope.recorded()),
                scope.groupId(),
                scope.leagueId());
    }

    static void requirePermitted(
            PermissionService permissionService,
            PermissionPrincipal principal,
            PlaygroundResourceAction action,
            ResourceAttributeEnricher side) {
        PermissionResource resource = PermissionResource.builder()
                .kind(GAME_SIDE)
                .attributes(side.enrich())
                .build();
        if (!Boolean.TRUE.equals(permissionService
                .hasPermission(principal, new PermissionActionsOnResource(resource, action))
                .get(action))) {
            throw new AccessDeniedException("User cannot " + action + " on " + GAME_SIDE);
        }
    }
}
