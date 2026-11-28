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

    Optional<GameMember> findByGame_IdAndUser_Id(Long gameId, Long userId);

    /** Batch counterpart of {@link #findByGame_IdAndUser_Id} — used by Game.viewerGameRole. */
    List<GameMember> findByGame_IdInAndUser_Id(Collection<Long> gameIds, Long userId);

    @EntityGraph(attributePaths = "user")
    Window<GameMember> findWithUserByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Window<GameMember> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    /** Unpaged OWNER + EDITOR members of one game — league notification recipients (#15). */
    List<GameMember> findByGame_Id(Long gameId);
}
