package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface VolleyballStatisticsRepository
        extends JpaRepository<VolleyballStatistics, Long>, JpaSpecificationExecutor<VolleyballStatistics> {

    Optional<VolleyballStatistics> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
