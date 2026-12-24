package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatsSaveResult;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

abstract class AbstractStatisticService<T extends AbstractStatistic> implements StatisticService<T> {

    private final StatisticCategory<T> category;
    private final StatisticSaver statisticSaver;
    private final PermissionService permissionService;
    private final GamePermissionPrincipals gamePermissionPrincipals;

    protected AbstractStatisticService(
            StatisticCategory<T> category,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        this.category = category;
        this.statisticSaver = statisticSaver;
        this.permissionService = permissionService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<T> getStats(
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(userIds)) {
            return Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset());
        }
        return visibleStats(
                ofGamesAndUsers(gameIds, userIds), scrollable, principal, blockedUserContext, linkGrantedGameIds);
    }

    protected Window<T> visibleStats(
            Specification<T> requested,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds) {
        principal = Objects.requireNonNullElse(principal, SecurityUtil.getAnonymousUser());

        Set<Long> blockedUserIds =
                BlockedUserContext.orEmpty(blockedUserContext).getBlockedUserIds();
        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal, blockedUserIds);
        PlanResourcesResult statPlan = permissionService.planResources(permPrincipal, category.resourceName(), "read");
        QueryPlanResult<T> statResult = JpaQueryPlanAdapter.toSpecification(statPlan, Map.of());

        return switch (statResult) {
            case QueryPlanResult.AlwaysDenied<?> _ ->
                Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset(), false);
            case QueryPlanResult.AlwaysAllowed<?> _ ->
                executeWithGameVisibility(requested, scrollable, permPrincipal, blockedUserIds, linkGrantedGameIds);
            case QueryPlanResult.Conditional<?> _ ->
                throw new IllegalStateException("Unexpected CONDITIONAL plan result for " + category.resourceName()
                        + " READ. Statistic policies should produce ALWAYS_ALLOWED for read.");
        };
    }

    private Window<T> executeWithGameVisibility(
            Specification<T> requested,
            Scrollable scrollable,
            PermissionPrincipal permPrincipal,
            Set<Long> blockedUserIds,
            Set<Long> linkGrantedGameIds) {
        PlanResourcesResult gamePlan =
                permissionService.planResources(permPrincipal, GameVisibilityAttributeMaps.GAME_RESOURCE_NAME, "read");
        Map<String, AttributeMapping<T>> gameAttrMap =
                GameVisibilityAttributeMaps.forJpa(root -> root.get("game"), linkGrantedGameIds);
        QueryPlanResult<T> gameResult = JpaQueryPlanAdapter.toSpecification(gamePlan, gameAttrMap);

        Specification<T> spec = requested;
        if (!blockedUserIds.isEmpty()) {
            spec = spec.and((root, _, cb) -> cb.not(root.get("user").get("id").in(blockedUserIds)));
        }

        switch (gameResult) {
            case QueryPlanResult.AlwaysDenied<?> _ -> {
                return Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset(), false);
            }
            case QueryPlanResult.Conditional<T> c -> spec = spec.and(c.specification());
            case QueryPlanResult.AlwaysAllowed<?> _ -> {}
        }

        return category.repository()
                .findBy(
                        spec,
                        query -> query.sortBy(scrollable.sort())
                                .limit(scrollable.limit().max())
                                .scroll(scrollable.position()));
    }

    private Specification<T> ofGamesAndUsers(Set<Long> gameIds, Set<Long> userIds) {
        boolean hasGameIds = !CollectionUtils.isEmpty(gameIds);
        boolean hasUserIds = !CollectionUtils.isEmpty(userIds);

        if (hasGameIds && hasUserIds) {
            return (root, _, cb) -> cb.and(
                    root.get("game").get("id").in(gameIds),
                    root.get("user").get("id").in(userIds));
        } else if (hasUserIds) {
            return (root, _, _) -> root.get("user").get("id").in(userIds);
        } else {
            return (root, _, _) -> root.get("game").get("id").in(gameIds);
        }
    }

    @Override
    public StatsSaveResult<T> saveStats(
            StatsSaveRequest request, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        return statisticSaver.save(category, request, principal, blockedUserContext, this::onSaved);
    }

    protected void onSaved(List<T> rows) {}
}
