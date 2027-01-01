package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameStatsPresenceImpl implements GameStatsPresence {

    private final StatisticCategories categories;

    @Autowired
    GameStatsPresenceImpl(StatisticCategories categories) {
        this.categories = categories;
    }

    @Override
    public Set<Long> findGamesWithNumbersAmong(Collection<Long> gameIds) {
        Set<Long> withNumbers = new HashSet<>();
        if (!gameIds.isEmpty()) {
            for (StatCategory category : StatCategory.values()) {
                addGamesWithNumbers(categories.of(category), gameIds, withNumbers);
            }
        }
        return withNumbers;
    }

    private static <T extends AbstractStatistic> void addGamesWithNumbers(
            StatisticCategory<T> category, Collection<Long> gameIds, Set<Long> withNumbers) {
        category.repository().findByAthlete_Game_IdIn(gameIds).stream()
                .filter(category.sheet()::holdsAValue)
                .map(AbstractStatistic::getGameId)
                .forEach(withNumbers::add);
    }
}
