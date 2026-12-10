package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.tennis.TennisStats;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TennisStatsRepository extends JpaRepository<TennisStats, Long>, JpaSpecificationExecutor<TennisStats> {

    Optional<TennisStats> findByGame_IdAndUser_Id(Long gameId, Long userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from TennisStats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
