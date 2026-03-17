package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.pickleball.PickleballStatistics;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface PickleballStatisticsRepository
        extends JpaRepository<PickleballStatistics, Long>, JpaSpecificationExecutor<PickleballStatistics> {

    Optional<PickleballStatistics> findByGameIdAndPlayerId(Long gameId, Long playerId);

    Window<PickleballStatistics> findAllByPlayer_IdIn(
            Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    Window<PickleballStatistics> findAllByGame_IdIn(Set<Long> gameIds, ScrollPosition position, Limit limit, Sort sort);

    Window<PickleballStatistics> findAllByGame_IdInAndPlayer_IdIn(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);
}
