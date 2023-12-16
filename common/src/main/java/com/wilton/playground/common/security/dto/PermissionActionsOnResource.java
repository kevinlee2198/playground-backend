package com.wilton.playground.common.security.dto;

import com.wilton.playground.common.security.PlaygroundResourceAction;

import java.util.Set;

public class PermissionActionsOnResource {
    private final PermissionResource resource;
    private final Set<PlaygroundResourceAction> resourceActions;

    public PermissionActionsOnResource(PermissionResource resource, Set<PlaygroundResourceAction> resourceActions) {
        this.resource = resource;
        this.resourceActions = resourceActions;
    }

    public PermissionActionsOnResource(PermissionResource resource, PlaygroundResourceAction... resourceActions) {
        this.resource = resource;
        this.resourceActions = Set.of(resourceActions);
    }

    public PermissionResource getResource() {
        return resource;
    }

    public Set<PlaygroundResourceAction> getResourceActions() {
        return resourceActions;
    }

    public String[] getResourceActionsAsStrings() {
        return resourceActions.stream()
                .map(PlaygroundResourceAction::toString)
                .toArray(String[]::new);
    }
}
