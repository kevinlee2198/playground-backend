package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueTeamRepository extends JpaRepository<LeagueTeam, Long> {

    List<LeagueTeam> findBySeasonIdAndArchivedAtIsNull(Long seasonId);

    Window<LeagueTeam> findBySeasonIdAndArchivedAtIsNull(
            Long seasonId, ScrollPosition position, Limit limit, Sort sort);

    List<LeagueTeam> findByCaptainUserIdAndSeasonIdIn(Long userId, Collection<Long> seasonIds);

    List<LeagueTeam> findByIdIn(Collection<Long> ids);

    List<LeagueTeam> findByDivisionId(Long divisionId);

    @Query("select lt.id from LeagueTeam lt where lt.divisionId = :divisionId")
    Set<Long> findIdsByDivisionId(@Param("divisionId") Long divisionId);

    @Query("select distinct lt.divisionId from LeagueTeam lt"
            + " where lt.divisionId in :divisionIds and lt.archivedAt is null")
    Set<Long> findDivisionIdsWithAnActiveTeam(@Param("divisionIds") Collection<Long> divisionIds);

    @Query("select s.leagueId from LeagueTeam lt join Season s on s.id = lt.seasonId where lt.id = :teamId")
    Optional<Long> findLeagueIdById(@Param("teamId") Long teamId);

    @Query("select lt.id as teamId, s.leagueId as leagueId"
            + " from LeagueTeam lt join Season s on s.id = lt.seasonId where lt.id in :teamIds")
    List<LeagueOfTeamRow> findLeagueIdsByIds(@Param("teamIds") Collection<Long> teamIds);

    @Query("select lt from LeagueTeam lt join Season s on s.id = lt.seasonId "
            + "where lt.id = :teamId and s.leagueId = :leagueId")
    Optional<LeagueTeam> findInLeague(@Param("teamId") Long teamId, @Param("leagueId") Long leagueId);

    @Query("""
            select lt.id from LeagueTeam lt, Season s, Membership m
            where lt.captainUserId = :userId and lt.archivedAt is null
              and s.id = lt.seasonId
              and m.communityId = s.leagueId and m.person.userId = :userId and m.endedAt is null""")
    List<Long> findIdsWhereCaptain(@Param("userId") Long userId);

    @Query("""
            select lt.id from LeagueTeam lt, LeagueTeamRoster r
            where r.person.userId = :userId and r.removedAt is null
              and lt.id = r.teamId and lt.archivedAt is null""")
    Set<Long> findIdsWherePlayer(@Param("userId") Long userId);

    @Query("""
            select lt.id from LeagueTeam lt
            where lt.id in :teamIds and (lt.captainUserId = :userId or exists (
              select 1 from LeagueTeamRoster r
              where r.teamId = lt.id and r.person.userId = :userId and r.removedAt is null))""")
    Set<Long> findIdsWhereCaptainOrPlayer(@Param("teamIds") Collection<Long> teamIds, @Param("userId") Long userId);
}
