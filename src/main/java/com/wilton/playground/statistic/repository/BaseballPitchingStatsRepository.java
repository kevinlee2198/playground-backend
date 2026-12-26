package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import java.util.Optional;

public interface BaseballPitchingStatsRepository extends StatisticRepository<BaseballPitchingStats> {
    Optional<BaseballPitchingStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
