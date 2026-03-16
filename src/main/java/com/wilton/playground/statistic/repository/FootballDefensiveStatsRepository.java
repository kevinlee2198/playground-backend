package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface FootballDefensiveStatsRepository
        extends JpaRepository<FootballDefensiveStats, Long>, JpaSpecificationExecutor<FootballDefensiveStats> {
    Window<FootballDefensiveStats> findAllByPlayer_IdIn(
            Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    Window<FootballDefensiveStats> findAllByGame_IdIn(
            Set<Long> gameIds, ScrollPosition position, Limit limit, Sort sort);

    Window<FootballDefensiveStats> findAllByGame_IdInAndPlayer_IdIn(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);
}
