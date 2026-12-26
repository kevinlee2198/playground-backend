package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import java.util.Optional;

public interface BaseballBattingStatsRepository extends StatisticRepository<BaseballBattingStats> {
    Optional<BaseballBattingStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
