package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameStatsPresenceImplTest {

    private static final Long GAME_ID = 42L;

    @Mock
    private TennisStatsRepository tennis;

    @Mock
    private VolleyballStatsRepository volleyball;

    private final VolleyballStats firstRow = new VolleyballStats();
    private final VolleyballStats secondRow = new VolleyballStats();

    private GameStatsPresence gameStatsPresence;

    @BeforeEach
    void aGameWithTwoRowsWithoutNumbers() {
        MockitoAnnotations.openMocks(this);
        gameStatsPresence = new GameStatsPresenceImpl(new StatisticCategories(
                mock(), mock(), tennis, volleyball, mock(), mock(), mock(), mock(), mock(), mock(), mock()));
        when(tennis.findByAthlete_Game_IdInOrderByAthlete_IdAsc(Set.of(GAME_ID)))
                .thenReturn(List.of(new TennisStats()));
        when(volleyball.findByAthlete_Game_IdInOrderByAthlete_IdAsc(Set.of(GAME_ID)))
                .thenReturn(List.of(firstRow, secondRow));
    }

    @Test
    void rowsWhoseNumbersWereAllCleared_areNoNumbers() {
        assertThat(gameStatsPresence.hasNumbers(GAME_ID)).isFalse();
    }

    @Test
    void oneNumberOfOnePerson_isEnough_inAnyCategory_alsoZero() {
        VolleyballStats.SHEET.fields().getLast().write(secondRow, 0);

        assertThat(gameStatsPresence.hasNumbers(GAME_ID)).isTrue();
    }
}
