package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.volleyball.VolleyballStatistics;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface VolleyballStatisticsRepository
        extends JpaRepository<VolleyballStatistics, Long>, JpaSpecificationExecutor<VolleyballStatistics> {

    Optional<VolleyballStatistics> findByGameIdAndPlayerId(Long gameId, Long playerId);

    Window<VolleyballStatistics> findAllByPlayer_IdIn(
            Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    Window<VolleyballStatistics> findAllByGame_IdIn(
            Set<Long> gameIds, ScrollPosition position, Limit limit, Sort sort);

    Window<VolleyballStatistics> findAllByGame_IdInAndPlayer_IdIn(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);
}
