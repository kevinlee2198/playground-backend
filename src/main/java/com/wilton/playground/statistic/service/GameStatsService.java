package com.wilton.playground.statistic.service;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.AbstractStatistic;
import java.util.List;
import java.util.Set;

public interface GameStatsService {

    List<? extends AbstractStatistic> rowsOf(StatCategory category, Set<Long> gameIds);

    void pushChanged(Long gameId, StatCategory category);

    void deleteRows(Long gameId, SportType sportType, Set<Long> userIds);
}
