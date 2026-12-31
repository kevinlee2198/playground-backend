package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.security.GameVisibilityAttributeMaps;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.repository.StatisticRepository;
import com.wilton.playground.statistic.service.StatisticService;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.user.service.PersonDisplay;
import dev.cerbos.sdk.PlanResourcesResult;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

@Service
class StatisticServiceImpl implements StatisticService {

    private static final String ATHLETE_STATS = "athlete_stats";

    private final StatisticCategories categories;
    private final StatisticSaver statisticSaver;
    private final PermissionService permissionService;
    private final GamePermissionPrincipals gamePermissionPrincipals;

    @Autowired
    StatisticServiceImpl(
            StatisticCategories categories,
            StatisticSaver statisticSaver,
            PermissionService permissionService,
            GamePermissionPrincipals gamePermissionPrincipals) {
        this.categories = categories;
        this.statisticSaver = statisticSaver;
        this.permissionService = permissionService;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<? extends AbstractStatistic> getStats(
            StatCategory category,
            Set<Long> gameIds,
            Set<Long> userIds,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext,
            Set<Long> linkGrantedGameIds) {
        boolean ofCertainUsers = !CollectionUtils.isEmpty(userIds);
        Set<Long> shownUserIds = ofCertainUsers ? PersonDisplay.shown(userIds, blockedUserContext) : Set.of();
        boolean noneOfThemIsShown = ofCertainUsers && shownUserIds.isEmpty();
        boolean nothingIsAsked = !ofCertainUsers && CollectionUtils.isEmpty(gameIds);
        if (noneOfThemIsShown || nothingIsAsked) {
            return Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset());
        }
        return visibleStats(
                categories.of(category).repository(),
                ofGamesAndUsers(gameIds, shownUserIds),
                scrollable,
                principal,
                linkGrantedGameIds);
    }

    private <T extends AbstractStatistic> Window<T> visibleStats(
            StatisticRepository<T> repository,
            Specification<T> requested,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            Set<Long> linkGrantedGameIds) {
        PermissionPrincipal permPrincipal = gamePermissionPrincipals.build(principal);
        PlanResourcesResult statPlan = permissionService.planResources(permPrincipal, ATHLETE_STATS, "read");
        QueryPlanResult<T> statResult = JpaQueryPlanAdapter.toSpecification(statPlan, Map.of());

        return switch (statResult) {
            case QueryPlanResult.AlwaysDenied<?> _ ->
                Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset(), false);
            case QueryPlanResult.AlwaysAllowed<?> _ ->
                executeWithGameVisibility(repository, requested, scrollable, permPrincipal, linkGrantedGameIds);
            case QueryPlanResult.Conditional<?> _ ->
                throw new IllegalStateException("Unexpected CONDITIONAL plan result for " + ATHLETE_STATS
                        + " READ. The policy should produce ALWAYS_ALLOWED for read.");
        };
    }

    private <T extends AbstractStatistic> Window<T> executeWithGameVisibility(
            StatisticRepository<T> repository,
            Specification<T> requested,
            Scrollable scrollable,
            PermissionPrincipal permPrincipal,
            Set<Long> linkGrantedGameIds) {
        PlanResourcesResult gamePlan =
                permissionService.planResources(permPrincipal, GameVisibilityAttributeMaps.GAME_RESOURCE_NAME, "read");
        Map<String, AttributeMapping<T>> gameAttrMap =
                GameVisibilityAttributeMaps.forJpa(StatisticServiceImpl::gameOf, linkGrantedGameIds);
        QueryPlanResult<T> gameResult = JpaQueryPlanAdapter.toSpecification(gamePlan, gameAttrMap);

        Specification<T> spec = requested.and(ofWhoPlays()).and(withAthletes());

        switch (gameResult) {
            case QueryPlanResult.AlwaysDenied<?> _ -> {
                return Window.from(Collections.emptyList(), _ -> ScrollPosition.keyset(), false);
            }
            case QueryPlanResult.Conditional<T> c -> spec = spec.and(c.specification());
            case QueryPlanResult.AlwaysAllowed<?> _ -> {}
        }

        return repository.findBy(
                spec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    private static <T extends AbstractStatistic> Specification<T> ofGamesAndUsers(
            Set<Long> gameIds, Set<Long> userIds) {
        boolean hasGameIds = !CollectionUtils.isEmpty(gameIds);
        boolean hasUserIds = !CollectionUtils.isEmpty(userIds);

        if (hasGameIds && hasUserIds) {
            return (root, _, cb) ->
                    cb.and(gameOf(root).get("id").in(gameIds), accountOf(root).in(userIds));
        } else if (hasUserIds) {
            return (root, _, _) -> accountOf(root).in(userIds);
        } else {
            return (root, _, _) -> gameOf(root).get("id").in(gameIds);
        }
    }

    private static <T extends AbstractStatistic> Specification<T> ofWhoPlays() {
        return (root, _, cb) -> cb.isTrue(root.get("athlete").get("plays"));
    }

    private static <T extends AbstractStatistic> Specification<T> withAthletes() {
        return (root, _, _) -> {
            root.fetch("athlete").fetch("person");
            return null;
        };
    }

    private static Path<?> gameOf(Root<? extends AbstractStatistic> root) {
        return root.get("athlete").get("game");
    }

    private static Path<?> accountOf(Root<? extends AbstractStatistic> root) {
        return root.get("athlete").get("person").get("userId");
    }

    @Override
    public List<? extends AbstractStatistic> saveStats(
            StatCategory category, StatsSaveRequest request, PlaygroundPrincipal principal) {
        return statisticSaver.save(categories.of(category), request, principal);
    }
}
