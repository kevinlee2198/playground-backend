package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.statistic.domain.tennis.TennisStats;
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
    private BasketballStatsRepository basketball;

    @Mock
    private PickleballStatsRepository pickleball;

    @Mock
    private TennisStatsRepository tennis;

    @Mock
    private VolleyballStatsRepository volleyball;

    @Mock
    private BaseballBattingStatsRepository batting;

    @Mock
    private BaseballPitchingStatsRepository pitching;

    @Mock
    private BaseballFieldingStatsRepository fielding;

    @Mock
    private FootballOffensiveStatsRepository offensive;

    @Mock
    private FootballDefensiveStatsRepository defensive;

    @Mock
    private FootballSpecialTeamsStatsRepository specialTeams;

    @Mock
    private GameEventPublisher gameEventPublisher;

    private GameStatsServiceImpl gameStatsService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameStatsService = new GameStatsServiceImpl(
                new StatisticCategories(
                        basketball,
                        pickleball,
                        tennis,
                        volleyball,
                        batting,
                        pitching,
                        fielding,
                        offensive,
                        defensive,
                        specialTeams),
                gameEventPublisher);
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
            List<StatisticRepository<?>> expected =
                    switch (sport) {
                        case BASKETBALL -> List.of(basketball);
                        case PICKLEBALL -> List.of(pickleball);
                        case TENNIS -> List.of(tennis);
                        case VOLLEYBALL -> List.of(volleyball);
                        case FOOTBALL -> List.of(offensive, defensive, specialTeams);
                        case BASEBALL -> List.of(batting, pitching, fielding);
                        case SOCCER -> List.of();
                    };

            gameStatsService.deleteRows(GAME_ID, sport, USER_IDS);

            expected.forEach(repository -> verify(repository).deleteForGameAndUsers(GAME_ID, USER_IDS));
            verifyNoMoreInteractions(
                    basketball,
                    pickleball,
                    tennis,
                    volleyball,
                    batting,
                    pitching,
                    fielding,
                    offensive,
                    defensive,
                    specialTeams);
        }
    }
}
