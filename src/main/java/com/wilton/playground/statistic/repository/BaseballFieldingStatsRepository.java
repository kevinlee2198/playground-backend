package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import java.util.Optional;

public interface BaseballFieldingStatsRepository extends StatisticRepository<BaseballFieldingStats> {
    Optional<BaseballFieldingStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
