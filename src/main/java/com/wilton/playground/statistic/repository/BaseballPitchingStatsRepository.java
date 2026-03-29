package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface BaseballPitchingStatsRepository
        extends JpaRepository<BaseballPitchingStats, Long>, JpaSpecificationExecutor<BaseballPitchingStats> {
    Optional<BaseballPitchingStats> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
