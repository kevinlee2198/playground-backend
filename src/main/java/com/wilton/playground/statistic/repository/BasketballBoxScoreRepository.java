package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BasketballBoxScoreRepository
        extends JpaRepository<BasketballBoxScore, Long>, JpaSpecificationExecutor<BasketballBoxScore> {
    Optional<BasketballBoxScore> findByGameIdAndPlayerId(Long gameId, Long playerId);

    Window<BasketballBoxScore> findAllByPlayer_IdIn(
            Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    Window<BasketballBoxScore> findAllByGame_IdIn(Set<Long> gameIds, ScrollPosition position, Limit limit, Sort sort);

    Window<BasketballBoxScore> findAllByGame_IdInAndPlayer_IdIn(
            Set<Long> gameIds, Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    @Query(
            """
        SELECT new com.wilton.playground.statistic.domain.InternalPointBasedGameTeamScore(
            g.id,
            t.id,
            SUM(bs.points)
        )
        FROM Game g
        JOIN g.teamInstances t
        JOIN t.players p
        JOIN BasketballBoxScore bs ON bs.game.id = g.id AND bs.player.id = p.id
        WHERE g.id IN :gameIds
        GROUP BY g.id, t.id
    """)
    Set<InternalPointBasedGameTeamScore> findAllGameScores(@Param("gameIds") Set<Long> gameIds);
}
