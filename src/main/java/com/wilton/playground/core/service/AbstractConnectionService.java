package com.wilton.playground.core.service;

import static com.wilton.playground.common.security.SecurityUtil.buildPermissionActionsOnResource;
import static com.wilton.playground.common.security.SecurityUtil.convertPlaygroundUserToPermissionPrincipal;

import com.wilton.playground.common.domain.AbstractAuditingEntity;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;

public abstract class AbstractConnectionService<
        T extends AbstractAuditingEntity<?>, Q extends AbstractConnectionService.FetchQuery> {
    private static final int MAX_LOOPS = 5;
    protected final String resourceName;
    protected final PermissionService permissionService;

    protected AbstractConnectionService(String resourceName, PermissionService permissionService) {
        this.resourceName = resourceName;
        this.permissionService = permissionService;
    }

    protected Window<T> getEntityWithPermissionCheck(Q query, PlaygroundPrincipal principal) {
        List<T> accumulator = new ArrayList<>();
        Map<T, ScrollPosition> cursorMap = new IdentityHashMap<>();

        ScrollPosition currentPosition = query.getPosition();
        boolean dbHasMore = true;
        int itemsNeeded = query.getLimit().max();
        int loops = 0;

        while (accumulator.size() < itemsNeeded && dbHasMore && loops < MAX_LOOPS) {
            query.setPosition(currentPosition);
            query.setLimit(Limit.of(itemsNeeded));

            // 1. Fetch Batch
            Window<T> rawWindow = fetchFromDb(query);

            if (rawWindow.isEmpty()) {
                dbHasMore = false;
                break;
            }

            // 2. Batch Permission Check
            Map<String, Boolean> permissions =
                    checkBatchPermissions(rawWindow.getContent(), principal, PlaygroundResourceAction.READ);

            // 3. Filter & Accumulate
            List<T> rawContent = rawWindow.getContent();
            for (int i = 0; i < rawContent.size(); i++) {
                T item = rawContent.get(i);
                if (permissions.getOrDefault(item.getId().toString(), false)) {
                    accumulator.add(item);
                    cursorMap.put(item, rawWindow.positionAt(i));
                }
                if (accumulator.size() >= itemsNeeded) break;
            }

            // 4. Advance Cursor
            if (!rawWindow.isEmpty()) {
                currentPosition = rawWindow.positionAt(rawWindow.size() - 1);
            }
            dbHasMore = rawWindow.hasNext();
            loops++;
        }

        // 2. CLEANUP: Simplified boolean logic
        return Window.from(accumulator, index -> cursorMap.get(accumulator.get(index)), dbHasMore);
    }

    /**
     * Builds the permission check for a single entity. Subclasses may override this to inject
     * additional resource attributes (e.g. game-level context for statistics).
     *
     * @param entity the entity being checked
     * @param action the action being performed
     * @return the permission check descriptor
     */
    protected PermissionActionsOnResource buildPermissionCheck(T entity, PlaygroundResourceAction action) {
        return buildPermissionActionsOnResource(resourceName, entity, action);
    }

    protected Map<String, Boolean> checkBatchPermissions(
            List<T> entities, PermissionPrincipal permissionPrincipal, PlaygroundResourceAction action) {

        List<PermissionActionsOnResource> checks =
                entities.stream().map(e -> buildPermissionCheck(e, action)).toList();

        return permissionService.hasPermission(permissionPrincipal, checks).entrySet().stream()
                .collect(Collectors.toMap(
                        e -> e.getKey().getId(), e -> e.getValue().get(action)));
    }

    // Bridge method for the other callers still passing the raw User entity
    protected Map<String, Boolean> checkBatchPermissions(
            List<T> entities, PlaygroundPrincipal user, PlaygroundResourceAction action) {
        return checkBatchPermissions(entities, convertPlaygroundUserToPermissionPrincipal(user), action);
    }

    protected abstract Window<T> fetchFromDb(Q query);

    protected abstract static class FetchQuery {
        private ScrollPosition position;
        private Limit limit;
        private final Sort sort;

        protected FetchQuery(Scrollable scrollable) {
            this.position = scrollable.position();
            this.limit = scrollable.limit();
            this.sort = scrollable.sort();
        }

        public ScrollPosition getPosition() {
            return position;
        }

        public void setPosition(ScrollPosition position) {
            this.position = position;
        }

        public Limit getLimit() {
            return limit;
        }

        public void setLimit(Limit limit) {
            this.limit = limit;
        }

        public Sort getSort() {
            return sort;
        }
    }
}
