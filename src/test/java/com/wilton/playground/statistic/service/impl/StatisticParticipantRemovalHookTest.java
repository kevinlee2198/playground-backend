package com.wilton.playground.statistic.service.impl;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.statistic.service.GameStatsService;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class StatisticParticipantRemovalHookTest {

    private static final Long GAME_ID = 42L;

    private final GameStatsService gameStatsService = mock(GameStatsService.class);
    private final StatisticParticipantRemovalHook hook = new StatisticParticipantRemovalHook(gameStatsService);

    @Nested
    class OnAccountsRemoved {

        @Test
        void onAccountsRemoved_deletesTheirRows() {
            hook.onAccountsRemoved(GAME_ID, SportType.FOOTBALL, Set.of(7L, 9L));

            verify(gameStatsService).deleteRows(GAME_ID, SportType.FOOTBALL, Set.of(7L, 9L));
        }

        @Test
        void onAccountsRemoved_emptyUsers_deletesNothing() {
            hook.onAccountsRemoved(GAME_ID, SportType.FOOTBALL, Set.of());

            verifyNoInteractions(gameStatsService);
        }
    }
}
