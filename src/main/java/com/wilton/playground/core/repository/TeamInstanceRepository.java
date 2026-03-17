package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TeamInstance;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TeamInstanceRepository extends JpaRepository<TeamInstance, Long> {
    Window<TeamInstance> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "players")
    Window<TeamInstance> findAllByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = {"players", "players.playgroundUser"})
    Optional<TeamInstance> findWithPlayersAndUsersById(Long id);

    @EntityGraph(attributePaths = {"game", "players", "players.playgroundUser"})
    Window<TeamInstance> findWithGameAndPlayersAndUsersByIdIn(
            Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    boolean existsByGame_IdAndPlayers_Id(Long gameId, Long playerId);

    @Query("""
                        SELECT DISTINCT p.id
                        FROM TeamInstance ti
                        JOIN ti.players p
                        WHERE ti.game.id = :gameId
                          AND p.id IN :playerIds
                    """)
    Set<Long> findPlayerIdsInGame(@Param("gameId") Long gameId, @Param("playerIds") Set<Long> playerIds);

    @EntityGraph(attributePaths = "game")
    Window<TeamInstance> findWithGameByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"players", "players.playgroundUser"})
    Optional<TeamInstance> findWithLockAndPlayersAndUsersById(Long id);

    boolean existsByIdAndPlayers_Id(Long id, Long playerId);

    @Modifying
    @Query(value = """
                    INSERT INTO team_player (team_id, player_id)
                    SELECT :teamId, :playerId
                    WHERE (SELECT COUNT(*) FROM team_player WHERE team_id = :teamId) < :maxTeamSize
                    ON CONFLICT DO NOTHING
                    """, nativeQuery = true)
    int addPlayerToTeamInstance(
            @Param("teamId") Long teamId, @Param("playerId") Long playerId, @Param("maxTeamSize") int maxTeamSize);

    @Modifying
    @Query(value = """
                    INSERT INTO team_player (team_id, player_id)
                    SELECT :teamId, p.id FROM player p
                    WHERE p.id IN :playerIds
                      AND (SELECT COUNT(*) FROM team_player WHERE team_id = :teamId)
                          + (SELECT COUNT(*) FROM player p2
                             WHERE p2.id IN :playerIds
                               AND p2.id NOT IN (SELECT player_id FROM team_player WHERE team_id = :teamId))
                          <= :maxTeamSize
                    ON CONFLICT DO NOTHING
                    """, nativeQuery = true)
    int addPlayersToTeamInstance(
            @Param("teamId") Long teamId,
            @Param("playerIds") Set<Long> playerIds,
            @Param("maxTeamSize") int maxTeamSize);

    @Modifying
    @Query(
            value = "INSERT INTO team_player (team_id, player_id) SELECT :teamId, :playerId ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int addPlayerToTeamInstanceUncapped(@Param("teamId") Long teamId, @Param("playerId") Long playerId);

    @Modifying
    @Query(
            value =
                    "INSERT INTO team_player (team_id, player_id) SELECT :teamId, p.id FROM player p WHERE p.id IN :playerIds ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int addPlayersToTeamInstanceUncapped(@Param("teamId") Long teamId, @Param("playerIds") Set<Long> playerIds);

    @Modifying
    @Query(value = "DELETE FROM team_player WHERE team_id = :teamId AND player_id = :playerId", nativeQuery = true)
    int removePlayerFromTeamInstance(@Param("teamId") Long teamId, @Param("playerId") Long playerId);

    @Modifying
    @Query(value = "DELETE FROM team_player WHERE team_id = :teamId AND player_id IN :playerIds", nativeQuery = true)
    int removePlayersFromTeamInstance(@Param("teamId") Long teamId, @Param("playerIds") Set<Long> playerIds);

    @Query("""
            SELECT u.id FROM TeamInstance ti
            JOIN ti.players p
            JOIN p.playgroundUser u
            WHERE ti.game.id = :gameId
            """)
    Set<String> findUserIdsByGameId(@Param("gameId") Long gameId);
}
