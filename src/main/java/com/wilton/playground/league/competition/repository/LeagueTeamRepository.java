package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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

    Optional<LeagueTeam> findBySeasonIdAndRequestId(Long seasonId, UUID requestId);

    List<LeagueTeam> findByIdIn(Collection<Long> ids);

    List<LeagueTeam> findByDivisionId(Long divisionId);

    @Query("select lt.id from LeagueTeam lt where lt.divisionId = :divisionId")
    Set<Long> findIdsByDivisionId(@Param("divisionId") Long divisionId);

    @Query("select distinct lt.divisionId from LeagueTeam lt"
            + " where lt.divisionId in :divisionIds and lt.archivedAt is null")
    Set<Long> findDivisionIdsWithAnActiveTeam(@Param("divisionIds") Collection<Long> divisionIds);

    @Query("select lt.seasonId as seasonId, lt.divisionId as divisionId, count(lt) as teams from LeagueTeam lt"
            + " where lt.seasonId in :seasonIds and lt.archivedAt is null group by lt.seasonId, lt.divisionId")
    List<TeamsInSeasonRow> countActiveTeams(@Param("seasonIds") Collection<Long> seasonIds);

    @Query("select s.leagueId from LeagueTeam lt join Season s on s.id = lt.seasonId where lt.id = :teamId")
    Optional<Long> findLeagueIdById(@Param("teamId") Long teamId);

    @Query("select lt.id as teamId, s.leagueId as leagueId"
            + " from LeagueTeam lt join Season s on s.id = lt.seasonId where lt.id in :teamIds")
    List<LeagueOfTeamRow> findLeagueIdsByIds(@Param("teamIds") Collection<Long> teamIds);

    @Query("select lt from LeagueTeam lt join Season s on s.id = lt.seasonId "
            + "where lt.id = :teamId and s.leagueId = :leagueId")
    Optional<LeagueTeam> findInLeague(@Param("teamId") Long teamId, @Param("leagueId") Long leagueId);
}
