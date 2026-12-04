package com.wilton.playground.common.security.service;

import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.List;
import java.util.Map;

public interface PermissionService {

    Map<PlaygroundResourceAction, Boolean> hasPermission(
            PermissionPrincipal permissionPrincipal, PermissionActionsOnResource actionsOnResource);

    Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> hasPermission(
            PermissionPrincipal permissionPrincipal, List<PermissionActionsOnResource> actionsOnResources);

    PlanResourcesResult planResources(PermissionPrincipal principal, String resourceKind, String action);
}
