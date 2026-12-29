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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.util.CollectionUtils;

final class RosterResources {

    static final String GAME_SIDE = "game_side";

    private RosterResources() {}

    record RosterCheck(Long entityId, ResourceAttributeEnricher enricher) {}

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

    static ResourceAttributeEnricher singlesPlace(
            GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Long userId) {
        List<Long> memberUserIds = userId == null ? List.of() : List.of(userId);
        return side(scope, ownership, invitees, memberUserIds, userId);
    }

    static List<RosterCheck> sidePerTarget(
            Long sideId,
            GameAuthScope scope,
            GameOwnership ownership,
            GameInvitees invitees,
            List<Long> memberUserIds,
            Collection<Long> targetUserIds) {
        if (CollectionUtils.isEmpty(targetUserIds)) {
            return List.of(new RosterCheck(sideId, side(scope, ownership, invitees, memberUserIds, null)));
        }
        return targetUserIds.stream()
                .map(targetUserId ->
                        new RosterCheck(sideId, side(scope, ownership, invitees, memberUserIds, targetUserId)))
                .toList();
    }

    static void assertAllPermitted(
            PermissionService permissionService,
            PermissionPrincipal principal,
            String kind,
            PlaygroundResourceAction action,
            List<RosterCheck> checks,
            String denyMessage) {
        if (checks.isEmpty()) {
            throw new IllegalArgumentException("checks must not be empty");
        }
        if (checks.size() == 1) {
            RosterCheck check = checks.getFirst();
            String id = check.entityId() == null ? null : check.entityId().toString();
            Map<PlaygroundResourceAction, Boolean> result =
                    permissionService.hasPermission(principal, actionOn(kind, id, check, action));
            if (!Boolean.TRUE.equals(result.get(action))) {
                throw new AccessDeniedException(denyMessage);
            }
            return;
        }
        List<PermissionActionsOnResource> requests = new ArrayList<>();
        for (int index = 0; index < checks.size(); index++) {
            RosterCheck check = checks.get(index);
            String id = check.entityId() + "#" + index;
            requests.add(actionOn(kind, id, check, action));
        }
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> results =
                permissionService.hasPermission(principal, requests);
        for (PermissionActionsOnResource request : requests) {
            Map<PlaygroundResourceAction, Boolean> result = results.get(request.getResource());
            if (result == null || !Boolean.TRUE.equals(result.get(action))) {
                throw new AccessDeniedException(denyMessage);
            }
        }
    }

    private static PermissionActionsOnResource actionOn(
            String kind, String id, RosterCheck check, PlaygroundResourceAction action) {
        PermissionResource resource = PermissionResource.builder()
                .kind(kind)
                .id(id)
                .attributes(check.enricher().enrich())
                .build();
        return new PermissionActionsOnResource(resource, action);
    }
}
