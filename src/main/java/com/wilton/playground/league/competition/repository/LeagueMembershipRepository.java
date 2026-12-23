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
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LeagueMembershipRepository extends JpaRepository<LeagueMembership, Long> {

    Optional<LeagueMembership> findByLeagueIdAndUserIdAndDepartedAtIsNull(Long leagueId, Long userId);

    List<LeagueMembership> findByUserIdAndDepartedAtIsNull(Long userId);

    @Query("select m.leagueId as leagueId, m.role as role from LeagueMembership m"
            + " where m.userId = :userId and m.departedAt is null")
    List<LeagueRoleRow> findRoleRowsByUserId(@Param("userId") Long userId);

    List<LeagueMembership> findByLeagueIdInAndUserIdAndDepartedAtIsNull(Collection<Long> leagueIds, Long userId);

    long countByLeagueIdAndRoleAndDepartedAtIsNull(Long leagueId, LeagueRole role);

    long countByLeagueIdAndDepartedAtIsNull(Long leagueId);

    List<LeagueMembership> findTop3ByLeagueIdAndRoleAndDepartedAtIsNullOrderByAcceptedAtAscIdAsc(
            Long leagueId, LeagueRole role);

    List<LeagueMembership> findByLeagueIdAndDepartedAtIsNull(Long leagueId);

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
