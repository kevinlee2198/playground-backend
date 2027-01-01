package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import java.time.Instant;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameChangeRepository extends JpaRepository<GameChange, Long> {

    long countByGameIdAndByUserIdAndActionInAndChangedAtAfter(
            Long gameId, Long byUserId, Collection<GameChangeAction> actions, Instant after);
}
