package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.football.FootballSpecialTeamsStats;
import java.util.Collection;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FootballSpecialTeamsStatsRepository extends StatisticRepository<FootballSpecialTeamsStats> {

    @Modifying(flushAutomatically = true)
    @Query("delete from FootballSpecialTeamsStats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
