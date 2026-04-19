package com.wilton.playground.league.competition.repository;

import com.wilton.playground.league.competition.domain.League;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeagueRepository extends JpaRepository<League, Long> {

    Optional<League> findByOrganizationIdAndSlug(Long organizationId, String slug);

    boolean existsByOrganizationIdAndSlug(Long organizationId, String slug);
}
