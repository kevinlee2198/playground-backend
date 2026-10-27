package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueTeamRepository extends JpaRepository<LeagueTeam, Long> {

    List<LeagueTeam> findBySeasonId(Long seasonId);

    List<LeagueTeam> findBySeasonIdAndArchivedAtIsNull(Long seasonId);

    Window<LeagueTeam> findBySeasonIdAndArchivedAtIsNull(
            Long seasonId, ScrollPosition position, Limit limit, Sort sort);

    List<LeagueTeam> findByCaptainUserIdAndSeasonIdIn(Long userId, Collection<Long> seasonIds);

    List<LeagueTeam> findByIdIn(Collection<Long> ids);

    @Query("""
            select lt.id from LeagueTeam lt, Season s, LeagueMembership m
            where lt.captainUserId = :userId and lt.archivedAt is null
              and s.id = lt.seasonId
              and m.leagueId = s.leagueId and m.userId = :userId and m.departedAt is null""")
    List<Long> findIdsWhereCaptain(@Param("userId") Long userId);
}
