package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.GameSide;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GameSideRepository extends JpaRepository<GameSide, Long> {
    Optional<GameSide> findByGame_IdAndRequestId(Long gameId, UUID requestId);

    @Query("select p.side from GameAthlete p where p.game.id = :gameId and p.plays and p.person.userId = :userId")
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
            + " where p.game.id = :gameId and p.plays and p.person.userId = :userId"
            + " and p.side.leagueTeamId is not null")
    Set<Long> findLeagueTeamIdsByGameIdAndUserId(@Param("gameId") Long gameId, @Param("userId") Long userId);

    @Query("select s.id as sideId, p.id as athleteId, person.userId as userId"
            + " from GameSide s left join GameAthlete p on p.side = s left join p.person person"
            + " where s.game.id = :gameId")
    List<SideRosterRow> findRosterRowsByGameId(@Param("gameId") Long gameId);

    @Query("select s.id as sideId, p.id as athleteId, person.userId as userId"
            + " from GameSide s left join GameAthlete p on p.side = s and p.plays left join p.person person"
            + " where s.game.id = :gameId")
    List<SideRosterRow> findPlayingRosterRowsByGameId(@Param("gameId") Long gameId);

    /** Locks the side. Read its athletes afterwards: read before, they can be older than a change the lock waited for. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameSide> findWithLockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameSide> findWithLockByIdAndGame_Id(Long id, Long gameId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameSide> findWithLockByGame_IdOrderByIdAsc(Long gameId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<GameSide> findWithLockByGame_IdInOrderByIdAsc(Collection<Long> gameIds);

    long countByGame_Id(Long gameId);

    long countByLeagueTeamId(Long leagueTeamId);

    List<GameSide> findByGame_IdIn(Collection<Long> gameIds);

    List<GameSide> findByGame_IdInOrderBySideNumberAsc(Collection<Long> gameIds);

    @EntityGraph(attributePaths = "game")
    List<GameSide> findByIdIn(Collection<Long> ids);

    @Query("select coalesce(max(s.sideNumber), 0) + 1 from GameSide s where s.game.id = :gameId")
    int nextSideNumber(@Param("gameId") Long gameId);

    @Query("select p.game.id from GameAthlete p"
            + " where p.game.id in :gameIds and p.plays and p.person.userId = :userId")
    Set<Long> findGameIdsWhereUserIsRosterMember(
            @Param("gameIds") Collection<Long> gameIds, @Param("userId") Long userId);
}
