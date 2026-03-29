package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PickleballStatisticsRepository
        extends JpaRepository<PickleballStatistics, Long>, JpaSpecificationExecutor<PickleballStatistics> {

    Optional<PickleballStatistics> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
