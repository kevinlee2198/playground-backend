package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TeamInstance;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TeamInstanceRepository extends JpaRepository<TeamInstance, Long> {
    Window<TeamInstance> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "players")
    List<TeamInstance> findAllByIdIn(Set<Long> ids);

    boolean existsByGame_IdAndPlayers_Id(Long gameId, Long playerId);

    @Query(
            """
        SELECT DISTINCT p.id
        FROM TeamInstance ti
        JOIN ti.players p
        WHERE ti.game.id = :gameId
          AND p.id IN :playerIds
    """)
    Set<Long> findPlayerIdsInGame(@Param("gameId") Long gameId, @Param("playerIds") Set<Long> playerIds);
}
