package com.wilton.playground.statistic.repository.basketball;

import com.wilton.playground.domain.statistic.StatisticEntityId;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.domain.statistic.basketball.InternalBasketballGameTeamScore;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Set;

public interface BasketballBoxScoreRepository extends JpaRepository<BasketballBoxScore, StatisticEntityId> {

    Page<BasketballBoxScore> findAllByPlayer_IdIn(List<Long> playerIds, Pageable pageable);

    Page<BasketballBoxScore> findAllByGame_IdIn(List<Long> gameIds, Pageable pageable);

    Page<BasketballBoxScore> findAllByGame_IdInAndPlayer_IdIn(List<Long> gameIds, List<Long> playerIds, Pageable pageable);

    void deleteAllByGame_IdInAndPlayer_IdIn(Set<Long> gameIds, Set<Long> playerIds);

    @Query("SELECT new com.wilton.playground.domain.statistic.basketball.InternalBasketballGameTeamScore(g.id, t.id, SUM(bs.points)) " +
            "FROM Game g " +
            "JOIN g.teamInstances t " +
            "JOIN t.players p " +
            "JOIN BasketballBoxScore bs ON bs.game.id = g.id AND bs.player.id = p.id " +
            "WHERE g.id IN :gameIds " +
            "GROUP BY g.id, t.id")
    Set<InternalBasketballGameTeamScore> findAllGameScores(Set<Long> gameIds);
}
