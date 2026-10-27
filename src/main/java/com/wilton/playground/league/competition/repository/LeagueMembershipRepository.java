package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeagueMembershipRepository extends JpaRepository<LeagueMembership, Long> {

    Optional<LeagueMembership> findByLeagueIdAndUserIdAndDepartedAtIsNull(Long leagueId, Long userId);

    List<LeagueMembership> findByUserIdAndDepartedAtIsNull(Long userId);

    List<LeagueMembership> findByLeagueIdInAndUserIdAndDepartedAtIsNull(Collection<Long> leagueIds, Long userId);

    long countByLeagueIdAndRoleAndDepartedAtIsNull(Long leagueId, LeagueRole role);

    long countByLeagueIdAndDepartedAtIsNull(Long leagueId);

    /** First three active members of one role by join date — {@code resolveInvite} display admins. */
    List<LeagueMembership> findTop3ByLeagueIdAndRoleAndDepartedAtIsNullOrderByAcceptedAtAscIdAsc(
            Long leagueId, LeagueRole role);

    /** Unpaged active members — notification recipient resolution (#7 season status). */
    List<LeagueMembership> findByLeagueIdAndDepartedAtIsNull(Long leagueId);

    /** Unpaged active members of one role — notification recipient resolution (league admins). */
    List<LeagueMembership> findByLeagueIdAndRoleAndDepartedAtIsNull(Long leagueId, LeagueRole role);

    Window<LeagueMembership> findByLeagueIdAndDepartedAtIsNull(
            Long leagueId, ScrollPosition position, Limit limit, Sort sort);

    Window<LeagueMembership> findByLeagueIdAndRoleAndDepartedAtIsNull(
            Long leagueId, LeagueRole role, ScrollPosition position, Limit limit, Sort sort);

    Window<LeagueMembership> findByLeagueIdAndDepartedAtIsNotNull(
            Long leagueId, ScrollPosition position, Limit limit, Sort sort);

    Window<LeagueMembership> findByUserIdAndDepartedAtIsNull(
            Long userId, ScrollPosition position, Limit limit, Sort sort);

    Window<LeagueMembership> findByUserIdAndRoleAndDepartedAtIsNull(
            Long userId, LeagueRole role, ScrollPosition position, Limit limit, Sort sort);
}
