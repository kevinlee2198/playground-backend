package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMember;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameMemberRepository extends JpaRepository<GameMember, Long> {

    Optional<GameMember> findByGameIdAndUserId(Long gameId, String userId);

    @EntityGraph(attributePaths = "user")
    Window<GameMember> findWithUserByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Batch lookup for @BatchMapping. Uses @EntityGraph to eagerly fetch the game association,
     * avoiding N+1 lazy loads when mapping results by game ID.
     */
    @EntityGraph(attributePaths = "game")
    Window<GameMember> findByGameIdInAndUserId(
            Set<Long> gameIds, String userId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameMember> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);
}
