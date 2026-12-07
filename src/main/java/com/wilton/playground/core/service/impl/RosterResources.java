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

final class RosterResources {

    private RosterResources() {}

    record RosterCheck(Long entityId, ResourceAttributeEnricher enricher) {}

    static ResourceAttributeEnricher teamInstance(
            GameAuthScope scope,
            GameOwnership ownership,
            GameInvitees invitees,
            List<Long> rosterUserIds,
            Long targetUserId) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.teamInstanceContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        scope.visibility(),
                        rosterUserIds,
                        invitees.pendingInviteeIds(),
                        invitees.acceptedInviteeIds(),
                        scope.status().name(),
                        targetUserId,
                        scope.recorded()),
                scope.groupId(),
                scope.leagueId());
    }

    static List<RosterCheck> teamInstancePerTarget(
            Long teamInstanceId,
            GameAuthScope scope,
            GameOwnership ownership,
            GameInvitees invitees,
            List<Long> rosterUserIds,
            Collection<Long> targetUserIds) {
        if (targetUserIds == null || targetUserIds.isEmpty()) {
            return List.of(
                    new RosterCheck(teamInstanceId, teamInstance(scope, ownership, invitees, rosterUserIds, null)));
        }
        return targetUserIds.stream()
                .map(targetUserId -> new RosterCheck(
                        teamInstanceId, teamInstance(scope, ownership, invitees, rosterUserIds, targetUserId)))
                .toList();
    }

    static ResourceAttributeEnricher individualParticipant(
            GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Long participantUserId) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.individualParticipantContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        scope.visibility(),
                        participantUserId,
                        invitees.pendingInviteeIds(),
                        invitees.acceptedInviteeIds(),
                        scope.status().name(),
                        scope.recorded()),
                scope.groupId(),
                scope.leagueId());
    }

    static List<RosterCheck> individualPerUser(
            GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Collection<Long> userIds) {
        return userIds.stream()
                .map(userId -> new RosterCheck(null, individualParticipant(scope, ownership, invitees, userId)))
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
            String id = (check.entityId() == null ? "new" : check.entityId().toString()) + "#" + index;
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
