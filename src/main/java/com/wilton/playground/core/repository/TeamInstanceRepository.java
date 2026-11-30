package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TeamInstance;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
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

    @EntityGraph(attributePaths = "roster")
    Window<TeamInstance> findAllByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "guests")
    List<TeamInstance> findWithGuestsByIdIn(Set<Long> ids);

    @EntityGraph(attributePaths = "roster")
    Optional<TeamInstance> findWithRosterById(Long id);

    @EntityGraph(attributePaths = {"game", "roster"})
    Window<TeamInstance> findWithGameAndRosterByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    boolean existsByGame_IdAndRoster_Id(Long gameId, Long userId);

    @Query("""
                        SELECT DISTINCT u.id
                        FROM TeamInstance ti
                        JOIN ti.roster u
                        WHERE ti.game.id = :gameId
                          AND u.id IN :userIds
                    """)
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    /** The team instance's game id, read from the FK column without loading the {@code Game}. */
    @Query("select ti.game.id from TeamInstance ti where ti.id = :id")
    Optional<Long> findGameIdById(@Param("id") Long id);

    /** The distinct game ids of the given team instances, read from the FK column without loading any {@code Game}. */
    @Query("select distinct ti.game.id from TeamInstance ti where ti.id in :ids")
    Set<Long> findGameIdsByIdIn(@Param("ids") Collection<Long> ids);

    /** Unlocked, scalar: each team's game id and roster user ids; a team with no members gives one row with a null user. */
    @Query("select ti.id as teamInstanceId, ti.game.id as gameId, u.id as userId"
            + " from TeamInstance ti left join ti.roster u where ti.id in :ids")
    List<TeamRosterRow> findRosterRowsByIdIn(@Param("ids") Collection<Long> ids);

    @EntityGraph(attributePaths = "game")
    Window<TeamInstance> findWithGameByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "roster")
    Optional<TeamInstance> findWithLockAndRosterById(Long id);

    boolean existsByIdAndRoster_Id(Long id, Long userId);

    @Modifying
    @Query(value = """
                    INSERT INTO team_instance_members (team_instance_id, user_id)
                    SELECT :teamId, :userId
                    WHERE (SELECT COUNT(*) FROM team_instance_members WHERE team_instance_id = :teamId) < :maxTeamSize
                    ON CONFLICT DO NOTHING
                    """, nativeQuery = true)
    int addUserToTeamInstance(
            @Param("teamId") Long teamId, @Param("userId") Long userId, @Param("maxTeamSize") int maxTeamSize);

    @Modifying
    @Query(value = """
                    INSERT INTO team_instance_members (team_instance_id, user_id)
                    SELECT :teamId, u.id FROM playground_user u
                    WHERE u.id IN :userIds
                      AND (SELECT COUNT(*) FROM team_instance_members WHERE team_instance_id = :teamId)
                          + (SELECT COUNT(*) FROM playground_user u2
                             WHERE u2.id IN :userIds
                               AND u2.id NOT IN (SELECT user_id FROM team_instance_members WHERE team_instance_id = :teamId))
                          <= :maxTeamSize
                    ON CONFLICT DO NOTHING
                    """, nativeQuery = true)
    int addUsersToTeamInstance(
            @Param("teamId") Long teamId, @Param("userIds") Set<Long> userIds, @Param("maxTeamSize") int maxTeamSize);

    @Modifying
    @Query(
            value =
                    "INSERT INTO team_instance_members (team_instance_id, user_id) SELECT :teamId, :userId ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int addUserToTeamInstanceUncapped(@Param("teamId") Long teamId, @Param("userId") Long userId);

    @Modifying
    @Query(
            value =
                    "INSERT INTO team_instance_members (team_instance_id, user_id) SELECT :teamId, u.id FROM playground_user u WHERE u.id IN :userIds ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int addUsersToTeamInstanceUncapped(@Param("teamId") Long teamId, @Param("userIds") Set<Long> userIds);

    @Modifying
    @Query(
            value = "DELETE FROM team_instance_members WHERE team_instance_id = :teamId AND user_id = :userId",
            nativeQuery = true)
    int removeUserFromTeamInstance(@Param("teamId") Long teamId, @Param("userId") Long userId);

    @Modifying
    @Query(
            value = "DELETE FROM team_instance_members WHERE team_instance_id = :teamId AND user_id IN :userIds",
            nativeQuery = true)
    int removeUsersFromTeamInstance(@Param("teamId") Long teamId, @Param("userIds") Set<Long> userIds);

    @Query("""
            SELECT u.id FROM TeamInstance ti
            JOIN ti.roster u
            WHERE ti.game.id = :gameId
            """)
    Set<Long> findUserIdsByGameId(@Param("gameId") Long gameId);

    long countBySourceTeamId(Long sourceTeamId);

    /**
     * Batch lookup of all {@code TeamInstance} rows belonging to a set of games. Used by
     * {@code GameOutcomeService} to resolve winners across many games in one query.
     */
    List<TeamInstance> findByGame_IdIn(Collection<Long> gameIds);

    /** Like {@link #findByGame_IdIn}, with each roster fetched in the same query. */
    @EntityGraph(attributePaths = "roster")
    List<TeamInstance> findWithRosterByGame_IdIn(Collection<Long> gameIds);

    /**
     * Returns the subset of {@code gameIds} where the given user is a roster member of any
     * {@code TeamInstance} in that game. Used by the {@code Game.viewerLeagueRole} batch resolver
     * to compute PARTICIPANT membership across many games in a single query.
     */
    @Query("""
            SELECT DISTINCT ti.game.id FROM TeamInstance ti
            JOIN ti.roster u
            WHERE ti.game.id IN :gameIds
              AND u.id = :userId
            """)
    Set<Long> findGameIdsWhereUserIsRosterMember(
            @Param("gameIds") Collection<Long> gameIds, @Param("userId") Long userId);
}
