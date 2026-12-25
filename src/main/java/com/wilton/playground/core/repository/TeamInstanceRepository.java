package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TeamInstance;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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

    Optional<TeamInstance> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    @EntityGraph(attributePaths = "roster")
    Window<TeamInstance> findAllByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "guests")
    List<TeamInstance> findWithGuestsByIdIn(Set<Long> ids);

    @EntityGraph(attributePaths = "game")
    List<TeamInstance> findWithGameByIdInOrderByIdAsc(Collection<Long> ids);

    @Query("""
                        SELECT DISTINCT u.id
                        FROM TeamInstance ti
                        JOIN ti.roster u
                        WHERE ti.game.id = :gameId
                          AND u.id IN :userIds
                    """)
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    @Query("select ti.game.id from TeamInstance ti where ti.id = :id")
    Optional<Long> findGameIdById(@Param("id") Long id);

    @Query("select distinct ti.game.id from TeamInstance ti where ti.id in :ids")
    Set<Long> findGameIdsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select ti.sourceTeamId from TeamInstance ti where ti.game.id = :gameId and ti.sourceTeamId is not null")
    List<Long> findSourceTeamIdsByGameId(@Param("gameId") Long gameId);

    @Query("select ti.id as teamInstanceId, ti.game.id as gameId, u.id as userId"
            + " from TeamInstance ti left join ti.roster u where ti.id in :ids")
    List<TeamRosterRow> findRosterRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select ti.id as teamInstanceId, ti.game.id as gameId, u.id as userId"
            + " from TeamInstance ti left join ti.roster u where ti.game.id = :gameId")
    List<TeamRosterRow> findRosterRowsByGameId(@Param("gameId") Long gameId);

    @Query("select ti.id as teamInstanceId, count(g) as guestCount"
            + " from TeamInstance ti join ti.guests g where ti.game.id = :gameId group by ti.id")
    List<TeamGuestCount> findGuestCountsByGameId(@Param("gameId") Long gameId);

    @EntityGraph(attributePaths = "game")
    Window<TeamInstance> findWithGameByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Locks the team without fetching its roster, so that the roster's first read comes after the lock. A roster
     * fetched by the locking statement itself can be older than a change the lock waited for.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TeamInstance> findWithLockById(Long id);

    /**
     * Locks several teams like {@link #findWithLockById}, in ascending id order. Read their rosters afterwards. Pass a
     * non-empty collection.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<TeamInstance> findWithLockByIdInOrderByIdAsc(Collection<Long> ids);

    /** Locks all teams of a game like {@link #findWithLockByIdInOrderByIdAsc}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<TeamInstance> findWithLockByGame_IdOrderByIdAsc(Long gameId);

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

    List<TeamInstance> findByGame_IdIn(Collection<Long> gameIds);

    @EntityGraph(attributePaths = "roster")
    List<TeamInstance> findWithRosterByGame_IdIn(Collection<Long> gameIds);

    @Query("""
            SELECT DISTINCT ti.game.id FROM TeamInstance ti
            JOIN ti.roster u
            WHERE ti.game.id IN :gameIds
              AND u.id = :userId
            """)
    Set<Long> findGameIdsWhereUserIsRosterMember(
            @Param("gameIds") Collection<Long> gameIds, @Param("userId") Long userId);
}
