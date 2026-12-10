package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BaseballFieldingStatsRepository
        extends JpaRepository<BaseballFieldingStats, Long>, JpaSpecificationExecutor<BaseballFieldingStats> {
    Optional<BaseballFieldingStats> findByGame_IdAndUser_Id(Long gameId, Long userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from BaseballFieldingStats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
