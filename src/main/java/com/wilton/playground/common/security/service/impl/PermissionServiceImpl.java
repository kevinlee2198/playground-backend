package com.wilton.playground.common.security.service.impl;

import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.util.StreamUtil;
import dev.cerbos.sdk.CerbosBlockingClient;
import dev.cerbos.sdk.CheckResourcesRequestBuilder;
import dev.cerbos.sdk.PlanResourcesResult;
import dev.cerbos.sdk.builders.Principal;
import dev.cerbos.sdk.builders.Resource;
import dev.cerbos.sdk.builders.ResourceAction;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.commons.collections4.CollectionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.util.Pair;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class PermissionServiceImpl implements PermissionService {
    private static final Logger log = LoggerFactory.getLogger(PermissionServiceImpl.class);

    // Cerbos rejects a CheckResources request above server.requestLimits.maxResourcesPerRequest (default 50).
    static final int MAX_RESOURCES_PER_CERBOS_REQUEST = 50;

    private final CerbosBlockingClient cerbosBlockingClient;

    @Autowired
    public PermissionServiceImpl(CerbosBlockingClient cerbosBlockingClient) {
        this.cerbosBlockingClient = cerbosBlockingClient;
    }

    @Override
    public Map<PlaygroundResourceAction, Boolean> hasPermission(
            PermissionPrincipal permissionPrincipal, PermissionActionsOnResource actionsOnResource) {
        if (actionsOnResource == null) {
            return Collections.emptyMap();
        }

        Principal principal = initPrincipal(permissionPrincipal);

        Resource resource = initResource(actionsOnResource);
        actionsOnResource
                .getResource()
                .getAttributes()
                .forEach((key, value) -> resource.withAttribute(key, value.getAttributeValue()));

        Map<String, Boolean> resultMap = cerbosBlockingClient
                .check(principal, resource, actionsOnResource.getResourceActionsAsStrings())
                .getAll();
        resultMap.forEach((action, allowed) -> {
            if (!allowed) {
                log.debug(
                        "Cerbos denied: user {}, resource {}{}, action {}",
                        permissionPrincipal.getId(),
                        actionsOnResource.getResource().getKind(),
                        formatResourceId(actionsOnResource.getResource().getId()),
                        action);
            }
        });
        return convertResultMap(resultMap);
    }

    @Override
    public Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> hasPermission(
            PermissionPrincipal permissionPrincipal, List<PermissionActionsOnResource> actionsOnResources) {
        if (CollectionUtils.isEmpty(actionsOnResources)) {
            return Collections.emptyMap();
        }

        Principal principal = initPrincipal(permissionPrincipal);

        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> merged = new HashMap<>();
        for (int from = 0; from < actionsOnResources.size(); from += MAX_RESOURCES_PER_CERBOS_REQUEST) {
            int to = Math.min(from + MAX_RESOURCES_PER_CERBOS_REQUEST, actionsOnResources.size());
            merged.putAll(checkChunk(permissionPrincipal, principal, actionsOnResources.subList(from, to)));
        }
        return merged;
    }

    private Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> checkChunk(
            PermissionPrincipal permissionPrincipal,
            Principal principal,
            List<PermissionActionsOnResource> actionsOnResources) {
        CheckResourcesRequestBuilder requestBuilder = cerbosBlockingClient.batch(principal);
        ResourceAction[] resourceResourceActions = actionsOnResources.stream()
                .map(this::convertActionOnResourceToResourceAction)
                .toArray(ResourceAction[]::new);
        requestBuilder.addResources(resourceResourceActions);

        return StreamUtil.zip(
                        actionsOnResources.stream(), requestBuilder.check().results())
                .map(pair -> {
                    Map<PlaygroundResourceAction, Boolean> resultMap =
                            convertResultMap(pair.getSecond().getAll());
                    resultMap.forEach((action, allowed) -> {
                        if (!allowed) {
                            log.debug(
                                    "Cerbos denied (batch): user {}, resource {}{}, action {}",
                                    permissionPrincipal.getId(),
                                    pair.getFirst().getResource().getKind(),
                                    formatResourceId(
                                            pair.getFirst().getResource().getId()),
                                    action);
                        }
                    });
                    return Pair.of(pair.getFirst().getResource(), resultMap);
                })
                .collect(Collectors.toMap(Pair::getFirst, Pair::getSecond));
    }

    @Override
    public PlanResourcesResult planResources(
            PermissionPrincipal permissionPrincipal, String resourceKind, String action) {
        Principal principal = initPrincipal(permissionPrincipal);
        Resource resource = Resource.newInstance(resourceKind);
        PlanResourcesResult result = cerbosBlockingClient.plan(principal, resource, action);
        log.debug(
                "Cerbos planResources: user {}, resource {}, action {}, filter {}",
                permissionPrincipal.getId(),
                resourceKind,
                action,
                planFilterLabel(result));
        return result;
    }

    // Every Cerbos call (single, batch, plan) builds its principal here, so derived roles that read
    // request.principal.attr see the same attributes on every path.
    private Principal initPrincipal(PermissionPrincipal permissionPrincipal) {
        Principal principal = Principal.newInstance(
                permissionPrincipal.getId(), permissionPrincipal.getRoles().toArray(String[]::new));
        permissionPrincipal
                .getAttributes()
                .forEach((key, value) -> principal.withAttribute(key, value.getAttributeValue()));
        return principal;
    }

    private Resource initResource(PermissionActionsOnResource actionsOnResource) {
        return StringUtils.hasText(actionsOnResource.getResource().getId())
                ? Resource.newInstance(
                        actionsOnResource.getResource().getKind(),
                        actionsOnResource.getResource().getId())
                : Resource.newInstance(actionsOnResource.getResource().getKind());
    }

    private ResourceAction initResourceAction(PermissionActionsOnResource actionsOnResource) {
        return StringUtils.hasText(actionsOnResource.getResource().getId())
                ? ResourceAction.newInstance(
                        actionsOnResource.getResource().getKind(),
                        actionsOnResource.getResource().getId())
                : ResourceAction.newInstance(actionsOnResource.getResource().getKind());
    }

    private ResourceAction convertActionOnResourceToResourceAction(PermissionActionsOnResource actionsOnResource) {
        ResourceAction resourceAction =
                initResourceAction(actionsOnResource).withActions(actionsOnResource.getResourceActionsAsStrings());
        actionsOnResource
                .getResource()
                .getAttributes()
                .forEach((key, value) -> resourceAction.withAttribute(key, value.getAttributeValue()));
        return resourceAction;
    }

    private Map<PlaygroundResourceAction, Boolean> convertResultMap(Map<String, Boolean> resultMap) {
        return resultMap.entrySet().stream()
                .collect(Collectors.toMap(
                        entry -> PlaygroundResourceAction.fromStringIgnoreCase(entry.getKey()), Map.Entry::getValue));
    }

    private static String formatResourceId(String id) {
        return id != null ? "/" + id : "";
    }

    private static String planFilterLabel(PlanResourcesResult result) {
        if (result.isAlwaysAllowed()) {
            return "ALWAYS_ALLOWED";
        }
        if (result.isAlwaysDenied()) {
            return "ALWAYS_DENIED";
        }
        return "CONDITIONAL";
    }
}
