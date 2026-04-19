package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeagueMembershipRepository extends JpaRepository<LeagueMembership, Long> {

    Optional<LeagueMembership> findByLeagueIdAndUserIdAndDepartedAtIsNull(Long leagueId, Long userId);

    List<LeagueMembership> findByLeagueIdAndDepartedAtIsNull(Long leagueId);

    List<LeagueMembership> findByUserIdAndDepartedAtIsNull(Long userId);

    long countByLeagueIdAndRoleAndDepartedAtIsNull(Long leagueId, LeagueRole role);
}
