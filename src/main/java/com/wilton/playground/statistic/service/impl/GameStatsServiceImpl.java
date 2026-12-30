package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import com.wilton.playground.statistic.service.GameStatsService;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class GameStatsServiceImpl implements GameStatsService {

    private final StatisticCategories categories;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameStatsServiceImpl(StatisticCategories categories, GameEventPublisher gameEventPublisher) {
        this.categories = categories;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    public List<? extends AbstractStatistic> rowsOf(StatCategory category, Set<Long> gameIds) {
        return categories
                .of(category)
                .repository()
                .findByAthlete_Game_IdInAndAthlete_PlaysTrueOrderByAthlete_IdAsc(gameIds);
    }

    @Override
    public void pushChanged(Long gameId, StatCategory category) {
        gameEventPublisher.pushStatsChanged(gameId, category, () -> rowsOf(category, Set.of(gameId)));
    }
}
