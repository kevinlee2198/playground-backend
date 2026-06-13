package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    Window<Game> findByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findBySeasonId(Long seasonId, ScrollPosition position, Limit limit, Sort sort);

    Window<Game> findBySeasonIdAndGameStatus(
            Long seasonId, GameStatus gameStatus, ScrollPosition position, Limit limit, Sort sort);
}
