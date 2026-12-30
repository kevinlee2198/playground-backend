package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.GameAthleteRemovalHook;
import com.wilton.playground.statistic.service.GameStatsService;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class StatisticAthleteRemovalHook implements GameAthleteRemovalHook {

    private final GameStatsService gameStatsService;

    @Autowired
    StatisticAthleteRemovalHook(GameStatsService gameStatsService) {
        this.gameStatsService = gameStatsService;
    }

    @Override
    public void onAccountsRemoved(Long gameId, SportType sportType, Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        gameStatsService.deleteRows(gameId, sportType, userIds);
    }
}
