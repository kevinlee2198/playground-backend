package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BasketballStatsRepository
        extends JpaRepository<BasketballStats, Long>, JpaSpecificationExecutor<BasketballStats> {
    Optional<BasketballStats> findByGame_IdAndUser_Id(Long gameId, Long userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from BasketballStats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);

    @Query("""
        SELECT new com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore(
            g.id,
            t.id,
            SUM(bs.points)
        )
        FROM Game g
        JOIN g.teamInstances t
        JOIN t.roster u
        JOIN BasketballStats bs ON bs.game.id = g.id AND bs.user.id = u.id
        WHERE g.id IN :gameIds
        GROUP BY g.id, t.id
    """)
    Set<InternalPointBasedGameTeamScore> findAllGameScores(@Param("gameIds") Set<Long> gameIds);
}
