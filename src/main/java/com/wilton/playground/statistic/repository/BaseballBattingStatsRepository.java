package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballBattingStats;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface BaseballBattingStatsRepository
        extends JpaRepository<BaseballBattingStats, Long>, JpaSpecificationExecutor<BaseballBattingStats> {
    Optional<BaseballBattingStats> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
