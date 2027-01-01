package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import java.time.Instant;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameChangeRepository extends JpaRepository<GameChange, Long> {

    Window<GameChange> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    long countByGameIdAndByUserIdAndActionInAndChangedAtAfter(
            Long gameId, Long byUserId, Collection<GameChangeAction> actions, Instant after);
}
