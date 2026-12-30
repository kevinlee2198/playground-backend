package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;

class StatisticServiceImplTest {

    private static final Scrollable FIRST_TEN =
            new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

    private final BasketballStatsRepository basketball = mock(BasketballStatsRepository.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final StatisticServiceImpl service = new StatisticServiceImpl(
            new StatisticCategories(
                    basketball, mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock()),
            mock(StatisticSaver.class),
            permissions,
            new GamePermissionPrincipals(
                    _ -> new CommunityAccess(Set.of(), Set.of(), Set.of(), Set.of(), Set.of()), mock()));

    @Test
    void readsWhatThePlansAllow() {
        plans("player_stats", allowed());
        plans("game", allowed());
        BasketballStats row = new BasketballStats();
        when(basketball.findBy(any(Specification.class), any()))
                .thenReturn(Window.from(List.of(row), _ -> ScrollPosition.offset(), false));

        assertThat(rowsOfGames(Set.of(1L))).isEqualTo(List.of(row));
    }

    @Test
    void readsNothing_whenThePlanDenies() {
        plans("player_stats", denied());

        assertThat(rowsOfGames(Set.of(1L))).isEmpty();
        verifyNoInteractions(basketball);
    }

    @Test
    void readsNothing_whenNoGameMayBeSeen() {
        plans("player_stats", allowed());
        plans("game", denied());

        assertThat(rowsOfGames(Set.of(1L))).isEmpty();
        verifyNoInteractions(basketball);
    }

    @Test
    void rejectsAConditionalPlan() {
        PlanResourcesResult conditional = mock(PlanResourcesResult.class);
        when(conditional.getCondition()).thenReturn(Optional.empty());
        plans("player_stats", conditional);

        assertThatThrownBy(() -> rowsOfGames(Set.of(1L))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void readsNothing_withoutGamesAndPlayers() {
        assertThat(rowsOfGames(Set.of())).isEmpty();
        verifyNoInteractions(permissions, basketball);
    }

    private List<? extends AbstractStatistic> rowsOfGames(Set<Long> gameIds) {
        return service.getStats(
                        StatCategory.BASKETBALL,
                        gameIds,
                        Set.of(),
                        FIRST_TEN,
                        TestConstants.principal(1L),
                        null,
                        Set.of())
                .getContent();
    }

    private void plans(String resource, PlanResourcesResult plan) {
        when(permissions.planResources(any(PermissionPrincipal.class), eq(resource), eq("read")))
                .thenReturn(plan);
    }

    private static PlanResourcesResult allowed() {
        PlanResourcesResult plan = mock(PlanResourcesResult.class);
        when(plan.isAlwaysAllowed()).thenReturn(true);
        return plan;
    }

    private static PlanResourcesResult denied() {
        PlanResourcesResult plan = mock(PlanResourcesResult.class);
        when(plan.isAlwaysDenied()).thenReturn(true);
        return plan;
    }
}
