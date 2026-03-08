package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMember;
import java.util.List;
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
    List<GameMember> findByGameId(Long gameId);

    /**
     * Batch lookup for @BatchMapping. Uses @EntityGraph to eagerly fetch the game association,
     * avoiding N+1 lazy loads when mapping results by game ID.
     */
    @EntityGraph(attributePaths = "game")
    List<GameMember> findByGameIdInAndUserId(Set<Long> gameIds, String userId);

    Window<GameMember> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);
}
