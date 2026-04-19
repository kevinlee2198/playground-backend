package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeagueTeamRosterRepository extends JpaRepository<LeagueTeamRoster, Long> {

    List<LeagueTeamRoster> findByTeamIdAndRemovedAtIsNull(Long teamId);

    Optional<LeagueTeamRoster> findByTeamIdAndPlayerIdAndRemovedAtIsNull(Long teamId, Long playerId);

    List<LeagueTeamRoster> findByPlayerIdAndRemovedAtIsNull(Long playerId);
}
