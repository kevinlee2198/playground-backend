package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface BaseballFieldingStatsRepository
        extends JpaRepository<BaseballFieldingStats, Long>, JpaSpecificationExecutor<BaseballFieldingStats> {
    Optional<BaseballFieldingStats> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
