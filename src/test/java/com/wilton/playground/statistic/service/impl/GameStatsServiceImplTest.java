package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.AthleteStats;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameStatsServiceImplTest {

    private static final Long GAME_ID = 42L;

    @Mock
    private TennisStatsRepository tennis;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private GameStatsServiceImpl gameStatsService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        StatisticCategories categories = new StatisticCategories(
                mock(), mock(), tennis, mock(), mock(), mock(), mock(), mock(), mock(), mock(), mock());
        gameStatsService = new GameStatsServiceImpl(categories, gameEventPublisher);
    }

    @Test
    void pushChanged_leavesTheReadingToTheSubscribers() {
        List<TennisStats> rows = List.of(new TennisStats());
        when(tennis.findByAthlete_Game_IdInAndAthlete_PlaysTrueOrderByAthlete_IdAsc(Set.of(GAME_ID)))
                .thenReturn(rows);

        gameStatsService.pushChanged(GAME_ID, StatCategory.TENNIS);

        ArgumentCaptor<Supplier<List<? extends AthleteStats>>> read = ArgumentCaptor.captor();
        verify(gameEventPublisher).pushStatsChanged(eq(GAME_ID), eq(StatCategory.TENNIS), read.capture());
        verifyNoInteractions(tennis);
        assertThat(read.getValue().get()).isSameAs(rows);
    }
}
