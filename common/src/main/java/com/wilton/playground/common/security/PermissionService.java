package com.wilton.playground.common.security;

import com.wilton.playground.common.security.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.dto.PermissionPrincipal;

import java.util.Map;
import java.util.Set;

public interface PermissionService {

    /**
     * Check if a user (principal) has permission to perform actions on a resource
     *
     * @param permissionPrincipal the user performing the actions
     * @param actionsOnResource   the actions being performed on the resource
     * @return key is the action, value is true if accessible, false if not accessible
     */
    Map<PlaygroundResourceAction, Boolean> hasPermission(PermissionPrincipal permissionPrincipal, PermissionActionsOnResource actionsOnResource);

    /**
     * Check if a user (principal) has permission to perform actions on a resource
     *
     * @param permissionPrincipal the user performing the actions
     * @param actionsOnResources  the actions being performed on the resources
     */
    void hasPermission(PermissionPrincipal permissionPrincipal, Set<PermissionActionsOnResource> actionsOnResources);
}
