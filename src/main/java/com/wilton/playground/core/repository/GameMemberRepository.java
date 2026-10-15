package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameMember;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameMemberRepository extends JpaRepository<GameMember, Long> {

    Optional<GameMember> findByGameIdAndUserId(Long gameId, Long userId);

    /** Batch counterpart of {@link #findByGameIdAndUserId} — used by Game.viewerManagementRole. */
    List<GameMember> findByGameIdInAndUserId(Collection<Long> gameIds, Long userId);

    @EntityGraph(attributePaths = "user")
    Window<GameMember> findWithUserByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameMember> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    /** Unpaged OWNER + EDITOR members of one game — league notification recipients (#15). */
    List<GameMember> findByGameId(Long gameId);
}
