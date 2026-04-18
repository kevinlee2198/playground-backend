package com.wilton.playground.common.security.service;

import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.List;
import java.util.Map;

public interface PermissionService {

    /**
     * Check if a user (principal) has permission to perform actions on a resource
     *
     * @param permissionPrincipal the user performing the actions
     * @param actionsOnResource   the actions being performed on the resource
     * @return key is the action, value is true if accessible, false if not accessible
     */
    Map<PlaygroundResourceAction, Boolean> hasPermission(
            PermissionPrincipal permissionPrincipal, PermissionActionsOnResource actionsOnResource);

    /**
     * Check if a user (principal) has permission to perform actions on a resource
     *
     * @param permissionPrincipal the user performing the actions
     * @param actionsOnResources  the actions being performed on the resources
     * @return the key is the resource that is being acted upon (kind and id)
     *         the value is the map of the permissions - true if accessible, false if not accessible
     */
    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> hasPermission(
            PermissionPrincipal permissionPrincipal, List<PermissionActionsOnResource> actionsOnResources);

    /**
     * Obtain a Cerbos query plan for performing an action on a resource kind.
     * The result can be converted to a JPA Specification via JpaQueryPlanAdapter.
     *
     * @param principal    the principal performing the action
     * @param resourceKind the Cerbos resource kind (e.g. "game", "team-instance")
     * @param action       the action to plan (e.g. "read")
     * @return the PlanResourcesResult from Cerbos
     */
    PlanResourcesResult planResources(PermissionPrincipal principal, String resourceKind, String action);
}
