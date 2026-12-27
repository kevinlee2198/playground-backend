package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.repository.StatisticRepository;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameStatsServiceImplTest {

    private static final Long GAME_ID = 42L;
    private static final Set<Long> USER_IDS = Set.of(7L, 9L);

    @Mock
    private TennisStatsRepository tennis;

    @Mock
    private BaseballPitchingStatsRepository pitching;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private StatisticCategories categories;

    private GameStatsServiceImpl gameStatsService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        categories = new StatisticCategories(
                mock(), mock(), tennis, mock(), mock(), mock(), pitching, mock(), mock(), mock(), mock());
        gameStatsService = new GameStatsServiceImpl(categories, gameEventPublisher);
    }

    @Test
    void pushChanged_leavesTheReadingToTheSubscribers() {
        List<TennisStats> rows = List.of(new TennisStats());
        when(tennis.findByGame_IdInOrderByUser_IdAsc(Set.of(GAME_ID))).thenReturn(rows);

        gameStatsService.pushChanged(GAME_ID, StatCategory.TENNIS);

        ArgumentCaptor<Supplier<List<? extends PlayerStats>>> read = ArgumentCaptor.captor();
        verify(gameEventPublisher).pushStatsChanged(eq(GAME_ID), eq(StatCategory.TENNIS), read.capture());
        verifyNoInteractions(tennis);
        assertThat(read.getValue().get()).isSameAs(rows);
    }

    @Nested
    class DeleteRows {

        @Test
        void deleteRows_pushesOnlyTheCategoriesThatLostRows() {
            when(pitching.deleteForGameAndUsers(GAME_ID, USER_IDS)).thenReturn(1);

            gameStatsService.deleteRows(GAME_ID, SportType.BASEBALL, USER_IDS);

            verify(gameEventPublisher).pushStatsChanged(eq(GAME_ID), eq(StatCategory.BASEBALL_PITCHING), any());
            verifyNoMoreInteractions(gameEventPublisher);
        }

        @ParameterizedTest
        @EnumSource(SportType.class)
        void deleteRows_deletesFromExactlyThatSportsTables(SportType sport) {
            gameStatsService.deleteRows(GAME_ID, sport, USER_IDS);

            for (StatCategory category : StatCategory.values()) {
                StatisticRepository<?> repository = categories.of(category).repository();
                if (category.sportType() == sport) {
                    verify(repository).deleteForGameAndUsers(GAME_ID, USER_IDS);
                }
                verifyNoMoreInteractions(repository);
            }
        }
    }
}
