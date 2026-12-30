package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import java.util.Set;
import java.util.stream.Stream;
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
    public boolean hasNumbers(Long gameId) {
        return Stream.of(StatCategory.values()).map(categories::of).anyMatch(category -> hasNumbers(category, gameId));
    }

    private static <T extends AbstractStatistic> boolean hasNumbers(StatisticCategory<T> category, Long gameId) {
        return category.repository().findByAthlete_Game_IdInOrderByAthlete_IdAsc(Set.of(gameId)).stream()
                .anyMatch(category.sheet()::holdsAValue);
    }
}
