package com.wilton.playground.statistic.service.impl;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.statistic.repository.BaseballBattingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballFieldingStatsRepository;
import com.wilton.playground.statistic.repository.BaseballPitchingStatsRepository;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.repository.FootballDefensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballOffensiveStatsRepository;
import com.wilton.playground.statistic.repository.FootballSpecialTeamsStatsRepository;
import com.wilton.playground.statistic.repository.PickleballStatsRepository;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.repository.VolleyballStatsRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class StatisticParticipantRemovalHookTest {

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
    private FootballOffensiveStatsRepository offensive;

    @Mock
    private FootballDefensiveStatsRepository defensive;

    @Mock
    private FootballSpecialTeamsStatsRepository specialTeams;

    @Mock
    private BaseballBattingStatsRepository batting;

    @Mock
    private BaseballPitchingStatsRepository pitching;

    @Mock
    private BaseballFieldingStatsRepository fielding;

    private StatisticParticipantRemovalHook hook;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        hook = new StatisticParticipantRemovalHook(
                basketball,
                pickleball,
                tennis,
                volleyball,
                offensive,
                defensive,
                specialTeams,
                batting,
                pitching,
                fielding);
    }

    private Object[] allRepositories() {
        return new Object[] {
            basketball, pickleball, tennis, volleyball, offensive, defensive, specialTeams, batting, pitching, fielding
        };
    }

    private <T> T verifyDeletes(T repository, List<Object> expected) {
        return verify(repository, times(expected.contains(repository) ? 1 : 0));
    }

    @Nested
    class OnAccountsRemoved {

        @ParameterizedTest
        @EnumSource(SportType.class)
        void onAccountsRemoved_deletesFromExactlyThatSportsTables(SportType sport) {
            Map<SportType, List<Object>> expectedBySport = Map.of(
                    SportType.BASKETBALL, List.of(basketball),
                    SportType.PICKLEBALL, List.of(pickleball),
                    SportType.TENNIS, List.of(tennis),
                    SportType.VOLLEYBALL, List.of(volleyball),
                    SportType.FOOTBALL, List.of(offensive, defensive, specialTeams),
                    SportType.BASEBALL, List.of(batting, pitching, fielding),
                    SportType.SOFTBALL, List.of(),
                    SportType.SWIM, List.of());
            List<Object> expected = expectedBySport.get(sport);

            hook.onAccountsRemoved(GAME_ID, sport, USER_IDS);

            verifyDeletes(basketball, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(pickleball, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(tennis, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(volleyball, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(offensive, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(defensive, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(specialTeams, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(batting, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(pitching, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyDeletes(fielding, expected).deleteForGameAndUsers(GAME_ID, USER_IDS);
            verifyNoMoreInteractions(allRepositories());
        }

        @Test
        void onAccountsRemoved_emptyUsers_touchesNoRepository() {
            hook.onAccountsRemoved(GAME_ID, SportType.FOOTBALL, Set.of());

            verifyNoInteractions(allRepositories());
        }
    }
}
