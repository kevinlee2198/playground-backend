package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueTeamRepository extends JpaRepository<LeagueTeam, Long> {

    List<LeagueTeam> findBySeasonId(Long seasonId);

    List<LeagueTeam> findBySeasonIdAndArchivedAtIsNull(Long seasonId);

    @Query("select lt.id from LeagueTeam lt where lt.captainUserId = :userId and lt.archivedAt is null")
    List<Long> findIdsWhereCaptain(@Param("userId") Long userId);
}
