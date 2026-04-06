package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.pickleball.PickleballStats;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PickleballStatsRepository
        extends JpaRepository<PickleballStats, Long>, JpaSpecificationExecutor<PickleballStats> {

    Optional<PickleballStats> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
