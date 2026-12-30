package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueTeamRosterRepository extends JpaRepository<LeagueTeamRoster, Long> {

    List<LeagueTeamRoster> findByTeamIdAndRemovedAtIsNull(Long teamId);

    Window<LeagueTeamRoster> findByTeamId(Long teamId, ScrollPosition position, Limit limit, Sort sort);

    Window<LeagueTeamRoster> findByTeamIdAndRemovedAtIsNull(
            Long teamId, ScrollPosition position, Limit limit, Sort sort);

    Optional<LeagueTeamRoster> findByTeamIdAndPlayerIdAndRemovedAtIsNull(Long teamId, Long playerId);

    List<LeagueTeamRoster> findByPlayerIdAndRemovedAtIsNull(Long playerId);

    List<LeagueTeamRoster> findByIdIn(Collection<Long> ids);

    long countByPlayerIdAndRemovedAtIsNull(Long playerId);

    @Query("""
            select count(r) > 0 from LeagueTeamRoster r, LeaguePlayer p
            where r.teamId = :teamId
              and r.playerId = p.id
              and p.userId = :userId
              and r.removedAt is null
              and p.status <> com.wilton.playground.league.shared.domain.PlayerStatus.REMOVED
            """)
    boolean existsActiveRosterByTeamIdAndUserId(@Param("teamId") Long teamId, @Param("userId") Long userId);

    /** The teams these accounts play for in these seasons, the one joined first at the top. */
    @Query("""
            select s.leagueId as leagueId, p.userId as userId, t as team
            from LeagueTeamRoster r, LeaguePlayer p, LeagueTeam t, Season s
            where p.userId in :userIds
              and s.id in :seasonIds
              and r.playerId = p.id
              and r.teamId = t.id
              and t.seasonId = s.id
              and r.removedAt is null
              and t.archivedAt is null
              and p.status <> com.wilton.playground.league.shared.domain.PlayerStatus.REMOVED
            order by r.addedAt, r.id
            """)
    List<TeamOfPlayerRow> findTeamsOfPlayers(
            @Param("userIds") Collection<Long> userIds, @Param("seasonIds") Collection<Long> seasonIds);
}
