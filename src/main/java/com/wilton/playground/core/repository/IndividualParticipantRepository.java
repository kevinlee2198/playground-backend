package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.IndividualParticipant;
import java.util.List;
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

public interface IndividualParticipantRepository extends JpaRepository<IndividualParticipant, Long> {
    Optional<IndividualParticipant> findByGame_IdAndPlayer_Id(Long gameId, Long playerId);

    @EntityGraph(attributePaths = {"player", "player.playgroundUser", "game"})
    Optional<IndividualParticipant> findWithPlayerAndGameByGame_IdAndPlayer_Id(Long gameId, Long playerId);

    @EntityGraph(attributePaths = {"player", "player.playgroundUser", "game"})
    Optional<IndividualParticipant> findWithPlayerAndGameById(Long id);

    @EntityGraph(attributePaths = {"player", "player.playgroundUser", "game"})
    List<IndividualParticipant> findWithPlayerAndGameByIdIn(Set<Long> ids);

    Window<IndividualParticipant> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    void deleteByGame_IdAndPlayer_Id(Long gameId, Long playerId);

    @Query(
            """
            SELECT p.playgroundUser.id FROM IndividualParticipant ip
            JOIN ip.player p
            WHERE ip.game.id = :gameId
            """)
    Set<String> findUserIdsByGameId(@Param("gameId") Long gameId);

    @Query(
            """
            SELECT DISTINCT ip.player.id
            FROM IndividualParticipant ip
            WHERE ip.game.id = :gameId
              AND ip.player.id IN :playerIds
            """)
    Set<Long> findPlayerIdsInGame(@Param("gameId") Long gameId, @Param("playerIds") Set<Long> playerIds);
}
