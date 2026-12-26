package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.tennis.TennisStats;
import java.util.Optional;

public interface TennisStatsRepository extends StatisticRepository<TennisStats> {

    Optional<TennisStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
