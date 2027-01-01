package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.GameSide;
import jakarta.persistence.LockModeType;
import java.time.Instant;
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

    @Query("select s.game.id from GameSide s where s.id = :id")
    Optional<Long> findGameIdById(@Param("id") Long id);

    @Query("select s.game.id from GameSide s where s.leagueTeamId = :leagueTeamId")
    List<Long> findGameIdsByLeagueTeamId(@Param("leagueTeamId") Long leagueTeamId);

    @Query("select s.leagueTeamId from GameSide s where s.game.id = :gameId and s.leagueTeamId is not null")
    List<Long> findLeagueTeamIdsByGameId(@Param("gameId") Long gameId);

    @Query("select s.leagueTeamId from GameSide s where s.id = :id and s.game.id = :gameId")
    Optional<Long> findLeagueTeamIdByIdAndGameId(@Param("id") Long id, @Param("gameId") Long gameId);

    @Query("select p.side.leagueTeamId from GameAthlete p"
            + " where p.game.id = :gameId and p.plays and p.person.userId = :userId"
            + " and p.side.leagueTeamId is not null")
    Set<Long> findLeagueTeamIdsByGameIdAndUserId(@Param("gameId") Long gameId, @Param("userId") Long userId);

    @Query("select new com.wilton.playground.core.repository.SideIdRow(s.game.id, s.id, s.leagueTeamId)"
            + " from GameSide s where s.game.id in :gameIds")
    List<SideIdRow> findIdRowsByGameIdIn(@Param("gameIds") Collection<Long> gameIds);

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

    @Query("select distinct s.leagueTeamId from GameSide s join s.game g where s.leagueTeamId in :leagueTeamIds and "
            + ComingGames.JPQL)
    Set<Long> findLeagueTeamIdsWithAComingGame(
            @Param("leagueTeamIds") Collection<Long> leagueTeamIds, @Param("now") Instant now);

    @Query("select distinct s.leagueTeamId from GameSide s join GameResult r on r.id = s.game.id"
            + " where s.leagueTeamId in :leagueTeamIds and r.reportedAt is not null and r.confirmedAt is null")
    Set<Long> findLeagueTeamIdsWithAWaitingScore(@Param("leagueTeamIds") Collection<Long> leagueTeamIds);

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
