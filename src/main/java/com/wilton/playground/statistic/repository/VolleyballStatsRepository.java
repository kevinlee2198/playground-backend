package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.volleyball.VolleyballStats;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface VolleyballStatsRepository
        extends JpaRepository<VolleyballStats, Long>, JpaSpecificationExecutor<VolleyballStats> {

    Optional<VolleyballStats> findByGameIdAndUserId(Long gameId, Long userId);
}
