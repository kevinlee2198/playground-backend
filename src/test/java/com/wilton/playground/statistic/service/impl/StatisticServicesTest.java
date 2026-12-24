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
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.repository.StatisticRepository;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import com.wilton.playground.user.domain.PlaygroundUser;
import dev.cerbos.sdk.PlanResourcesResult;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;

class StatisticServicesTest {

    private static final Scrollable FIRST_TEN =
            new Scrollable(ScrollPosition.offset(), Limit.of(10), Sort.by(Sort.Direction.ASC, "id"));

    static Stream<Category<?, ?>> categories() {
        return Stream.of(
                new Category<>(
                        "basketball-stats",
                        BasketballStats::new,
                        BasketballStatsRepository.class,
                        (repository, saver, permissions, principals) -> new BasketballStatsServiceImpl(
                                repository, saver, permissions, principals, mock(GameEventPublisher.class))),
                new Category<>(
                        "volleyball-stats",
                        VolleyballStats::new,
                        VolleyballStatsRepository.class,
                        VolleyballStatsServiceImpl::new),
                new Category<>(
                        "tennis-stats", TennisStats::new, TennisStatsRepository.class, TennisStatsServiceImpl::new),
                new Category<>(
                        "pickleball-stats",
                        PickleballStats::new,
                        PickleballStatsRepository.class,
                        PickleballStatsServiceImpl::new),
                new Category<>(
                        "baseball-batting-stats",
                        BaseballBattingStats::new,
                        BaseballBattingStatsRepository.class,
                        BaseballBattingStatsServiceImpl::new),
                new Category<>(
                        "baseball-pitching-stats",
                        BaseballPitchingStats::new,
                        BaseballPitchingStatsRepository.class,
                        BaseballPitchingStatsServiceImpl::new),
                new Category<>(
                        "baseball-fielding-stats",
                        BaseballFieldingStats::new,
                        BaseballFieldingStatsRepository.class,
                        BaseballFieldingStatsServiceImpl::new),
                new Category<>(
                        "football-offensive-stats",
                        FootballOffensiveStats::new,
                        FootballOffensiveStatsRepository.class,
                        FootballOffensiveStatsServiceImpl::new),
                new Category<>(
                        "football-defensive-stats",
                        FootballDefensiveStats::new,
                        FootballDefensiveStatsRepository.class,
                        FootballDefensiveStatsServiceImpl::new),
                new Category<>(
                        "football-special-teams-stats",
                        FootballSpecialTeamsStats::new,
                        FootballSpecialTeamsStatsRepository.class,
                        FootballSpecialTeamsStatsServiceImpl::new));
    }

    @ParameterizedTest
    @MethodSource("categories")
    <T extends AbstractStatistic, R extends StatisticRepository<T>> void readsWhatThePlansAllow(
            Category<T, R> category) {
        Fixture<T, R> fixture = category.fixture();
        fixture.plans(category.resource(), allowed());
        fixture.plans("game", allowed());
        T row = category.row();
        when(fixture.repository().findBy(any(Specification.class), any())).thenReturn(window(row));

        assertThat(fixture.read(Set.of(1L), Set.of()).getContent()).containsExactly(row);
    }

    @ParameterizedTest
    @MethodSource("categories")
    <T extends AbstractStatistic, R extends StatisticRepository<T>> void readsNothing_whenThePlanDenies(
            Category<T, R> category) {
        Fixture<T, R> fixture = category.fixture();
        fixture.plans(category.resource(), denied());

        assertThat(fixture.read(Set.of(1L), Set.of()).getContent()).isEmpty();
        verifyNoInteractions(fixture.repository());
    }

    @ParameterizedTest
    @MethodSource("categories")
    <T extends AbstractStatistic, R extends StatisticRepository<T>> void readsNothing_whenNoGameMayBeSeen(
            Category<T, R> category) {
        Fixture<T, R> fixture = category.fixture();
        fixture.plans(category.resource(), allowed());
        fixture.plans("game", denied());

        assertThat(fixture.read(Set.of(1L), Set.of()).getContent()).isEmpty();
        verifyNoInteractions(fixture.repository());
    }

    @ParameterizedTest
    @MethodSource("categories")
    <T extends AbstractStatistic, R extends StatisticRepository<T>> void rejectsAConditionalPlan(
            Category<T, R> category) {
        Fixture<T, R> fixture = category.fixture();
        PlanResourcesResult conditional = mock(PlanResourcesResult.class);
        when(conditional.getCondition()).thenReturn(Optional.empty());
        fixture.plans(category.resource(), conditional);

        assertThatThrownBy(() -> fixture.read(Set.of(1L), Set.of())).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @MethodSource("categories")
    <T extends AbstractStatistic, R extends StatisticRepository<T>> void readsNothing_withoutGamesAndPlayers(
            Category<T, R> category) {
        Fixture<T, R> fixture = category.fixture();

        assertThat(fixture.read(Set.of(), Set.of()).getContent()).isEmpty();
        verifyNoInteractions(fixture.permissions(), fixture.repository());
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

    @SafeVarargs
    private static <T> Window<T> window(T... rows) {
        return Window.from(List.of(rows), _ -> ScrollPosition.offset(), false);
    }

    record Category<T extends AbstractStatistic, R extends StatisticRepository<T>>(
            String resource, Supplier<T> newRow, Class<R> repositoryType, ServiceConstructor<T, R> newService) {

        Fixture<T, R> fixture() {
            return new Fixture<>(this);
        }

        T row() {
            Game game = new Game();
            game.setId(1L);
            game.setGameStatus(GameStatus.IN_PROGRESS);
            game.setVisibility(GameVisibility.PUBLIC);
            game.setStatEntryMode(StatEntryMode.OPEN);
            PlaygroundUser user = new PlaygroundUser();
            user.setId(10L);
            T row = newRow.get();
            row.setId(100L);
            row.setGame(game);
            row.setUser(user);
            return row;
        }

        @Override
        public String toString() {
            return resource;
        }
    }

    interface ServiceConstructor<T extends AbstractStatistic, R extends StatisticRepository<T>> {

        AbstractStatisticService<T> create(
                R repository, StatisticSaver saver, PermissionService permissions, GamePermissionPrincipals principals);
    }

    private static final class Fixture<T extends AbstractStatistic, R extends StatisticRepository<T>> {

        private final R repository;
        private final PermissionService permissions = mock(PermissionService.class);
        private final AbstractStatisticService<T> service;

        Fixture(Category<T, R> category) {
            repository = mock(category.repositoryType());
            service = category.newService()
                    .create(
                            repository,
                            mock(StatisticSaver.class),
                            permissions,
                            new GamePermissionPrincipals(_ -> new GroupAccess(Set.of(), Set.of()), _ -> Set.of()));
        }

        R repository() {
            return repository;
        }

        PermissionService permissions() {
            return permissions;
        }

        Window<T> read(Set<Long> gameIds, Set<Long> userIds) {
            return service.getStats(gameIds, userIds, FIRST_TEN, TestConstants.principal(1L), null, Set.of());
        }

        void plans(String resource, PlanResourcesResult plan) {
            when(permissions.planResources(any(PermissionPrincipal.class), eq(resource), eq("read")))
                    .thenReturn(plan);
        }
    }
}
