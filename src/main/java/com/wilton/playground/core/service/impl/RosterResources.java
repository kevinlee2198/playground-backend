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

/**
 * Builds the {@code team-instance} and {@code individual-participant} Cerbos resources for roster writes, with the
 * account being added or removed as the target, and checks them. The self-join and self-remove rules compare that
 * target with the caller, so a resource without one passes only the manager rules.
 */
final class RosterResources {

    private RosterResources() {}

    /** One resource to check: the entity's id (null for an entity not yet created) and its attributes. */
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
                        targetUserId),
                scope.groupId(),
                scope.leagueId());
    }

    /**
     * One check per target, each with the same roster. No target gives one check without a target, which fails
     * closed: the manager rules can pass it, the self rules cannot.
     */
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
                        scope.status().name()),
                scope.groupId(),
                scope.leagueId());
    }

    /** One check per user, for participants not yet created. */
    static List<RosterCheck> individualPerUser(
            GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Collection<Long> userIds) {
        return userIds.stream()
                .map(userId -> new RosterCheck(null, individualParticipant(scope, ownership, invitees, userId)))
                .toList();
    }

    /**
     * Throws {@link AccessDeniedException} with {@code denyMessage} unless {@code action} is allowed on every check.
     * One check is sent on its own, with its entity id as the resource id. More are sent as one batch with the
     * synthetic ids {@code <entityId or "new">#<index>}, so the ids are unique and carry no user id; a false or
     * missing result is a denial.
     *
     * @throws IllegalArgumentException if {@code checks} is empty
     */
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
