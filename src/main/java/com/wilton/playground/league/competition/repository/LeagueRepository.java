package com.wilton.playground.league.competition.repository;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LeagueRepository extends JpaRepository<League, Long>, JpaSpecificationExecutor<League> {

    Optional<League> findByOrganizationIdAndSlug(Long organizationId, String slug);

    boolean existsByOrganizationIdAndSlug(Long organizationId, String slug);

    Window<League> findByVisibilityAndStatus(
            LeagueVisibility visibility, LeagueStatus status, ScrollPosition position, Limit limit, Sort sort);

    Window<League> findByVisibilityAndStatusAndSportType(
            LeagueVisibility visibility,
            LeagueStatus status,
            SportType sportType,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<League> findByVisibilityAndStatusAndNameContainingIgnoreCase(
            LeagueVisibility visibility,
            LeagueStatus status,
            String nameFragment,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<League> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    List<League> findByIdIn(Collection<Long> ids);

    List<League> findByOrganizationIdIn(Collection<Long> organizationIds);
}
