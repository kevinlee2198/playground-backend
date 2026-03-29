package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TennisStatisticsRepository
        extends JpaRepository<TennisStatistics, Long>, JpaSpecificationExecutor<TennisStatistics> {

    Optional<TennisStatistics> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
