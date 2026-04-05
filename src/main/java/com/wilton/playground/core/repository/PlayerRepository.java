package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Player;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PlayerRepository extends JpaRepository<Player, Long> {
    Optional<Player> findByPlaygroundUserId(String id);

    @EntityGraph(attributePaths = "playgroundUser")
    Optional<Player> findWithUserById(Long id);

    Window<Player> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "playgroundUser")
    Window<Player> findByPlaygroundUserIdIn(Collection<String> ids, ScrollPosition position, Limit limit, Sort sort);

    long countByIdIn(Collection<Long> ids);

    @EntityGraph(attributePaths = "playgroundUser")
    Window<Player> findWithUserByIdIn(Set<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);

    @Query("SELECT p.playgroundUser.id FROM Player p WHERE p.id = :playerId")
    Optional<String> findUserIdByPlayerId(@Param("playerId") Long playerId);
}
