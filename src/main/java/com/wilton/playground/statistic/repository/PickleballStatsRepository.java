package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import java.util.Optional;

public interface PickleballStatsRepository extends StatisticRepository<PickleballStats> {

    Optional<PickleballStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
