package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballDefensiveStats;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FootballDefensiveStatsRepository
        extends JpaRepository<FootballDefensiveStats, Long>, JpaSpecificationExecutor<FootballDefensiveStats> {

    @Modifying(flushAutomatically = true)
    @Query("delete from FootballDefensiveStats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
