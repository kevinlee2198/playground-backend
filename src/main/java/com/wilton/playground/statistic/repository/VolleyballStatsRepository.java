package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.util.Optional;

public interface VolleyballStatsRepository extends StatisticRepository<VolleyballStats> {

    Optional<VolleyballStats> findByGame_IdAndUser_Id(Long gameId, Long userId);
}
