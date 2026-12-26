package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import java.util.Optional;

public interface BasketballStatsRepository extends StatisticRepository<BasketballStats> {
    Optional<BasketballStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
