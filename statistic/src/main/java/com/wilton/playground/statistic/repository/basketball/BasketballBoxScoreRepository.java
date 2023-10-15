package com.wilton.playground.statistic.repository.basketball;

import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Set;

public interface BasketballBoxScoreRepository extends JpaRepository<BasketballBoxScore, StatisticEntityId> {

    Page<BasketballBoxScore> findAllByPlayer_IdIn(List<Long> playerIds, Pageable pageable);

    Page<BasketballBoxScore> findAllByGame_IdIn(List<Long> gameIds, Pageable pageable);

    Page<BasketballBoxScore> findAllByGame_IdInAndPlayer_IdIn(List<Long> gameIds, List<Long> playerIds, Pageable pageable);

    void deleteAllByGame_IdInAndPlayer_IdIn(Set<Long> gameIds, Set<Long> playerIds);
}
