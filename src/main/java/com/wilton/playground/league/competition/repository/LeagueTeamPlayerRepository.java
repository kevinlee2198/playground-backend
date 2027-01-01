package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.shared.domain.MembershipEndReason;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueTeamPlayerRepository extends JpaRepository<LeagueTeamPlayer, Long> {

    @EntityGraph(attributePaths = "person")
    Optional<LeagueTeamPlayer> findByIdAndEndedAtIsNull(Long id);

    @EntityGraph(attributePaths = "person")
    List<LeagueTeamPlayer> findByIdInAndEndedAtIsNull(Collection<Long> ids);

    @EntityGraph(attributePaths = "person")
    List<LeagueTeamPlayer> findByIdIn(Collection<Long> ids);

    @EntityGraph(attributePaths = "person")
    List<LeagueTeamPlayer> findByTeamIdInAndEndedAtIsNullOrderByJoinedAtAscIdAsc(Collection<Long> teamIds);

    @Query("""
            select p from LeagueTeamPlayer p join fetch p.person
            where p.teamId in :teamIds and (p.endedAt is null or p.endedAt > :since)
            order by p.joinedAt, p.id""")
    List<LeagueTeamPlayer> findNotEndedBefore(
            @Param("teamIds") Collection<Long> teamIds, @Param("since") Instant since);

    @EntityGraph(attributePaths = "person")
    List<LeagueTeamPlayer> findByTeamIdInAndCaptainTrueAndEndedAtIsNull(Collection<Long> teamIds);

    @Query("select p.teamId from LeagueTeamPlayer p where p.id = :id")
    Optional<Long> findTeamIdById(@Param("id") Long id);

    @Query("""
            select p from LeagueTeamPlayer p join fetch p.person, LeagueTeam t
            where t.id = p.teamId and t.seasonId = :seasonId and t.archivedAt is null and p.endedAt is null
              and (p.person.id = :personId or p.person.userId = :userId)
            order by p.joinedAt, p.id""")
    List<LeagueTeamPlayer> findActiveInSeason(
            @Param("seasonId") Long seasonId, @Param("personId") Long personId, @Param("userId") Long userId);

    @Query("""
            select p from LeagueTeamPlayer p, LeagueTeam t, Season s, Person given
            where p.endedAt is null and t.id = p.teamId and s.id = t.seasonId and s.leagueId = :leagueId
              and given.id = :personId and (p.person.id = given.id or p.person.userId = given.userId)
            order by p.id""")
    List<LeagueTeamPlayer> findActiveInLeague(@Param("personId") Long personId, @Param("leagueId") Long leagueId);

    List<LeagueTeamPlayer> findByPerson_IdAndEndReason(Long personId, MembershipEndReason endReason);

    @Query("""
            select distinct s.leagueId from LeagueTeamPlayer p, LeagueTeam t, Season s, Person given
            where p.captain and p.endedAt is null and t.id = p.teamId and s.id = t.seasonId
              and given.id = :personId and (p.person.id = given.id or p.person.userId = given.userId)""")
    Set<Long> findLeagueIdsWhereCaptain(@Param("personId") Long personId);

    @Query("""
            select p from LeagueTeamPlayer p join fetch p.person, LeagueTeam t, Season s, Person given
            where p.captain and p.endedAt is null and t.id = p.teamId and s.id = t.seasonId and s.leagueId = :leagueId
              and given.id = :personId and (p.person.id = given.id or p.person.userId = given.userId)""")
    List<LeagueTeamPlayer> findCaptainciesIn(@Param("leagueId") Long leagueId, @Param("personId") Long personId);

    @Query("select p.person.userId from LeagueTeamPlayer p"
            + " where p.teamId = :teamId and p.endedAt is null and p.person.userId is not null")
    Set<Long> findUserIdsOnTeam(@Param("teamId") Long teamId);

    @Query("""
            select p.person.userId from LeagueTeamPlayer p join LeagueTeam t on t.id = p.teamId
            where p.teamId in :teamIds and p.captain and p.endedAt is null and t.archivedAt is null
              and p.person.userId is not null""")
    Set<Long> findUserIdsOfCaptains(@Param("teamIds") Collection<Long> teamIds);

    @Query("""
            select p.teamId from LeagueTeamPlayer p join LeagueTeam t on t.id = p.teamId
            where p.person.userId = :userId and p.captain and p.endedAt is null and t.archivedAt is null""")
    Set<Long> findTeamIdsWhereCaptain(@Param("userId") Long userId);

    @Query("""
            select p.teamId from LeagueTeamPlayer p join LeagueTeam t on t.id = p.teamId
            where p.person.userId = :userId and p.endedAt is null and t.archivedAt is null""")
    Set<Long> findTeamIdsWherePlayer(@Param("userId") Long userId);

    @Query("""
            select p.teamId from LeagueTeamPlayer p join LeagueTeam t on t.id = p.teamId
            where p.person.id = :personId and t.archivedAt is null
              and (p.endedAt is null
                or p.endReason = com.wilton.playground.league.shared.domain.MembershipEndReason.CLAIMED)""")
    Set<Long> findTeamIdsByPersonId(@Param("personId") Long personId);

    @Query("select p.teamId from LeagueTeamPlayer p"
            + " where p.teamId in :teamIds and p.person.userId = :userId and p.endedAt is null")
    Set<Long> findTeamIdsWherePlayer(@Param("teamIds") Collection<Long> teamIds, @Param("userId") Long userId);

    @Query("""
            select s.leagueId as leagueId, given.id as personId, t as team
            from LeagueTeamPlayer p, LeagueTeam t, Season s, Person given
            where given.id in :personIds
              and (p.person.id = given.id or p.person.userId = given.userId)
              and s.id in :seasonIds
              and p.teamId = t.id
              and t.seasonId = s.id
              and p.endedAt is null
              and t.archivedAt is null
            order by p.joinedAt, p.id
            """)
    List<TeamOfPlayerRow> findTeamsOfPlayers(
            @Param("personIds") Collection<Long> personIds, @Param("seasonIds") Collection<Long> seasonIds);

    @Query("""
            select s.leagueId as leagueId, p.person.id as personId, t as team
            from LeagueTeamPlayer p, LeagueTeam t, Season s
            where p.person.id in :personIds
              and p.teamId = t.id
              and t.seasonId = s.id
              and (p.endedAt is null
                or p.endReason = com.wilton.playground.league.shared.domain.MembershipEndReason.CLAIMED)
              and t.archivedAt is null
            """)
    List<TeamOfPlayerRow> findTeamsOfPlayers(@Param("personIds") Collection<Long> personIds);

    @Query("""
            select side.id as sideId, person.userId as userId, person.id as personId, s.leagueId as leagueId,
                   p.number as number
            from LeagueTeamPlayer p join p.person person, GameSide side, LeagueTeam t, Season s
            where side.id in :sideIds
              and p.teamId = side.leagueTeamId
              and t.id = p.teamId
              and s.id = t.seasonId
              and (person.userId in :userIds or person.id in :personIds)
            order by case when p.endedAt is null then 1 else 0 end, p.joinedAt, p.id
            """)
    List<NumberOnSideRow> findNumbersOldestFirst(
            @Param("sideIds") Collection<Long> sideIds,
            @Param("userIds") Collection<Long> userIds,
            @Param("personIds") Collection<Long> personIds);
}
