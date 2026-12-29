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
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameSideRepository extends JpaRepository<GameSide, Long> {
    Window<GameSide> findByGame_Id(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    Optional<GameSide> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    @Query("select p.side from GameAthlete p where p.game.id = :gameId and p.person.userId = :userId")
    Optional<GameSide> findSideOfUser(@Param("gameId") Long gameId, @Param("userId") Long userId);

    @Query("select p.side from GameAthlete p where p.game.id = :gameId and p.requestId = :requestId")
    Optional<GameSide> findSideOfAthleteAddedWith(@Param("gameId") Long gameId, @Param("requestId") UUID requestId);

    @Query("select s.game.id from GameSide s where s.id = :id")
    Optional<Long> findGameIdById(@Param("id") Long id);

    /** Empty for a side without a league team, and for no such side. */
    @Query("select s.leagueTeamId from GameSide s where s.id = :id")
    Optional<Long> findLeagueTeamIdById(@Param("id") Long id);

    @Query("select s.leagueTeamId from GameSide s where s.game.id = :gameId and s.leagueTeamId is not null")
    List<Long> findLeagueTeamIdsByGameId(@Param("gameId") Long gameId);

    @Query("select p.side.leagueTeamId from GameAthlete p"
            + " where p.game.id = :gameId and p.person.userId = :userId and p.side.leagueTeamId is not null")
    Set<Long> findLeagueTeamIdsByGameIdAndUserId(@Param("gameId") Long gameId, @Param("userId") Long userId);

    @Query("select s.id as sideId, s.game.id as gameId, p.id as playerId, person.userId as userId"
            + " from GameSide s left join GameAthlete p on p.side = s left join p.person person where s.id in :ids")
    List<SideRosterRow> findRosterRowsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("select s.id as sideId, s.game.id as gameId, p.id as playerId, person.userId as userId"
            + " from GameSide s left join GameAthlete p on p.side = s left join p.person person"
            + " where s.game.id = :gameId")
    List<SideRosterRow> findRosterRowsByGameId(@Param("gameId") Long gameId);

    /** Locks the side. Read its players afterwards: read before, they can be older than a change the lock waited for. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameSide> findWithLockById(Long id);

    /** Like {@link #findWithLockById}, for a side of this game only. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameSide> findWithLockByIdAndGame_Id(Long id, Long gameId);

    /** Locks all sides of a game like {@link #findWithLockById}, in ascending id order. Read their players afterwards. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameSide> findWithLockByGame_IdOrderByIdAsc(Long gameId);

    long countByGame_Id(Long gameId);

    long countByLeagueTeamId(Long leagueTeamId);

    List<GameSide> findByGame_IdIn(Collection<Long> gameIds);

    List<GameSide> findByGame_IdInOrderBySideNumberAsc(Collection<Long> gameIds);

    @EntityGraph(attributePaths = "game")
    List<GameSide> findByIdIn(Collection<Long> ids);

    @Query("select coalesce(max(s.sideNumber), 0) + 1 from GameSide s where s.game.id = :gameId")
    int nextSideNumber(@Param("gameId") Long gameId);

    @Query("select p.game.id from GameAthlete p where p.game.id in :gameIds and p.person.userId = :userId")
    Set<Long> findGameIdsWhereUserIsRosterMember(
            @Param("gameIds") Collection<Long> gameIds, @Param("userId") Long userId);
}
