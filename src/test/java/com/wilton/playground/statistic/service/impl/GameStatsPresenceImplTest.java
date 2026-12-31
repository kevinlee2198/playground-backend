package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import com.wilton.playground.user.domain.Person;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameStatsPresenceImplTest {

    private static final Set<Long> GAME_IDS = Set.of(42L, 43L);

    @Mock
    private TennisStatsRepository tennis;

    @Mock
    private VolleyballStatsRepository volleyball;

    private final VolleyballStats firstRow = in(42L, new VolleyballStats());
    private final VolleyballStats secondRow = in(42L, new VolleyballStats());

    private GameStatsPresence gameStatsPresence;

    @BeforeEach
    void twoGamesWithRowsWithoutNumbers() {
        MockitoAnnotations.openMocks(this);
        gameStatsPresence = new GameStatsPresenceImpl(new StatisticCategories(
                mock(), mock(), tennis, volleyball, mock(), mock(), mock(), mock(), mock(), mock(), mock()));
        when(tennis.findByAthlete_Game_IdIn(GAME_IDS)).thenReturn(List.of(in(43L, new TennisStats())));
        when(volleyball.findByAthlete_Game_IdIn(GAME_IDS)).thenReturn(List.of(firstRow, secondRow));
    }

    @Test
    void rowsWhoseNumbersWereAllCleared_areNoNumbers() {
        assertThat(gameStatsPresence.findGamesWithNumbersAmong(GAME_IDS)).isEmpty();
    }

    @Test
    void oneNumberOfOnePerson_isEnough_inAnyCategory_alsoZero() {
        VolleyballStats.SHEET.fields().getLast().write(secondRow, 0);

        assertThat(gameStatsPresence.findGamesWithNumbersAmong(GAME_IDS)).containsExactly(42L);
    }

    private static <T extends AbstractStatistic> T in(Long gameId, T row) {
        Game game = new Game();
        game.setId(gameId);
        row.setAthlete(new GameAthlete(game, Person.ofAccount(1L), null));
        return row;
    }
}
