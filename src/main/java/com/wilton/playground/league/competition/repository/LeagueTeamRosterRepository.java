package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueTeamRosterRepository extends JpaRepository<LeagueTeamRoster, Long> {

    List<LeagueTeamRoster> findByTeamIdAndRemovedAtIsNull(Long teamId);

    Optional<LeagueTeamRoster> findByTeamIdAndPlayerIdAndRemovedAtIsNull(Long teamId, Long playerId);

    List<LeagueTeamRoster> findByPlayerIdAndRemovedAtIsNull(Long playerId);

    long countByPlayerIdAndRemovedAtIsNull(Long playerId);

    /**
     * Captain validation: a non-removed roster row exists on this team whose backing LeaguePlayer
     * is an active real user with the given {@code userId}. {@code LeagueTeamRoster.playerId} is
     * a loose FK, so a manual join is required (not expressible via derived method naming).
     */
    @Query("""
            select count(r) > 0 from LeagueTeamRoster r, LeaguePlayer p
            where r.teamId = :teamId
              and r.playerId = p.id
              and p.userId = :userId
              and r.removedAt is null
              and p.status <> com.wilton.playground.league.shared.domain.PlayerStatus.REMOVED
            """)
    boolean existsActiveRosterByTeamIdAndUserId(@Param("teamId") Long teamId, @Param("userId") Long userId);
}
