package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameChangeRepository extends JpaRepository<GameChange, Long> {

    Window<GameChange> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    long countByGameIdAndByUserIdAndActionInAndChangedAtAfter(
            Long gameId, Long byUserId, Collection<GameChangeAction> actions, Instant after);

    @Query("select distinct c.gameId from GameChange c where c.gameId in :gameIds and c.action in :actions")
    Set<Long> findGameIdsWithActionIn(
            @Param("gameIds") Collection<Long> gameIds, @Param("actions") Collection<GameChangeAction> actions);
}
