package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballOffensiveStats;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FootballOffensiveStatsRepository
        extends JpaRepository<FootballOffensiveStats, Long>, JpaSpecificationExecutor<FootballOffensiveStats> {
    Window<FootballOffensiveStats> findAllByPlayer_IdIn(
            Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    Window<FootballOffensiveStats> findAllByGame_IdIn(
            Set<Long> gameIds, ScrollPosition position, Limit limit, Sort sort);

    Window<FootballOffensiveStats> findAllByGame_IdInAndPlayer_IdIn(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);
}
