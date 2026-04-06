package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.tennis.TennisStats;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TennisStatsRepository extends JpaRepository<TennisStats, Long>, JpaSpecificationExecutor<TennisStats> {

    Optional<TennisStats> findByGameIdAndPlayerId(Long gameId, Long playerId);
}
