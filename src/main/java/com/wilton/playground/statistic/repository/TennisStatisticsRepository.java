package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.tennis.TennisStatistics;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TennisStatisticsRepository
        extends JpaRepository<TennisStatistics, Long>, JpaSpecificationExecutor<TennisStatistics> {

    Optional<TennisStatistics> findByGameIdAndPlayerId(Long gameId, Long playerId);

    Window<TennisStatistics> findAllByPlayer_IdIn(Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    Window<TennisStatistics> findAllByGame_IdIn(Set<Long> gameIds, ScrollPosition position, Limit limit, Sort sort);

    Window<TennisStatistics> findAllByGame_IdInAndPlayer_IdIn(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);
}
