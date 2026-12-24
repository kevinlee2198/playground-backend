package com.wilton.playground.statistic.repository;

import com.wilton.playground.statistic.domain.baseball.BaseballPitchingStats;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BaseballPitchingStatsRepository extends StatisticRepository<BaseballPitchingStats> {
    Optional<BaseballPitchingStats> findByGame_IdAndUser_Id(Long gameId, Long userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from BaseballPitchingStats s where s.game.id = :gameId and s.user.id in :userIds")
    int deleteForGameAndUsers(@Param("gameId") Long gameId, @Param("userIds") Collection<Long> userIds);
}
