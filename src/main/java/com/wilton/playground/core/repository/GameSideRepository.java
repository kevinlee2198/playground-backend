package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameSide;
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

public interface GameSideRepository extends JpaRepository<GameSide, Long> {
    Window<GameSide> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Optional<GameSide> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    Optional<GameSide> findByGame_IdAndRoster_Id(Long gameId, Long userId);

    @EntityGraph(attributePaths = "roster")
    Window<GameSide> findAllByIdIn(Set<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    @EntityGraph(attributePaths = "guests")
    List<GameSide> findWithGuestsByIdIn(Set<Long> ids);

    @Query("""
                        SELECT DISTINCT u.id
                        FROM GameSide s
                        JOIN s.roster u
                        WHERE s.game.id = :gameId
                          AND u.id IN :userIds
                    """)
    Set<Long> findUserIdsInGame(@Param("gameId") Long gameId, @Param("userIds") Set<Long> userIds);

    @Query("select s.game.id from GameSide s where s.id = :id")
    Optional<Long> findGameIdById(@Param("id") Long id);

    /** Empty for a side without a league team, and for no such side. */
    @Query("select s.leagueTeamId from GameSide s where s.id = :id")
    Optional<Long> findLeagueTeamIdById(@Param("id") Long id);

    @Query("select s.leagueTeamId from GameSide s where s.game.id = :gameId and s.leagueTeamId is not null")
    List<Long> findLeagueTeamIdsByGameId(@Param("gameId") Long gameId);

    @Query("select s.id as sideId, s.game.id as gameId, u.id as userId"
            + " from GameSide s left join s.roster u where s.id in :ids")
    List<SideRosterRow> findRosterRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select s.id as sideId, s.game.id as gameId, u.id as userId"
            + " from GameSide s left join s.roster u where s.game.id = :gameId")
    List<SideRosterRow> findRosterRowsByGameId(@Param("gameId") Long gameId);

    @Query("select s.id as sideId, count(g) as guestCount"
            + " from GameSide s join s.guests g where s.game.id = :gameId group by s.id")
    List<SideGuestCount> findGuestCountsByGameId(@Param("gameId") Long gameId);

    /**
     * Locks the side without fetching its members, so that their first read comes after the lock. Members fetched by
     * the locking statement itself can be older than a change the lock waited for.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameSide> findWithLockById(Long id);

    /** Locks all sides of a game like {@link #findWithLockById}, in ascending id order. Read their members afterwards. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameSide> findWithLockByGame_IdOrderByIdAsc(Long gameId);

    boolean existsByIdAndRoster_Id(Long id, Long userId);

    boolean existsByIdAndGuestsIsNotEmpty(Long id);

    @Modifying
    @Query(
            value =
                    "INSERT INTO team_instance_members (team_instance_id, user_id) SELECT :teamId, :userId ON CONFLICT DO NOTHING",
            nativeQuery = true)
    void addUserToTeamInstance(@Param("teamId") Long teamId, @Param("userId") Long userId);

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
            SELECT u.id FROM GameSide s
            JOIN s.roster u
            WHERE s.game.id = :gameId
            """)
    Set<Long> findUserIdsByGameId(@Param("gameId") Long gameId);

    long countByGame_Id(Long gameId);

    long countByLeagueTeamId(Long leagueTeamId);

    List<GameSide> findByGame_IdIn(Collection<Long> gameIds);

    List<GameSide> findByGame_IdInOrderBySideNumberAsc(Collection<Long> gameIds);

    @Query("select coalesce(max(s.sideNumber), 0) + 1 from GameSide s where s.game.id = :gameId")
    int nextSideNumber(@Param("gameId") Long gameId);

    @Query("""
            SELECT DISTINCT s.game.id FROM GameSide s
            JOIN s.roster u
            WHERE s.game.id IN :gameIds
              AND u.id = :userId
            """)
    Set<Long> findGameIdsWhereUserIsRosterMember(
            @Param("gameIds") Collection<Long> gameIds, @Param("userId") Long userId);
}
