package com.wilton.playground.league.casual.repository;

import com.wilton.playground.league.casual.domain.StandingRsvp;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StandingRsvpRepository extends JpaRepository<StandingRsvp, Long> {

    Optional<StandingRsvp> findBySeriesIdAndUserId(Long seriesId, Long userId);

    List<StandingRsvp> findBySeriesId(Long seriesId);

    List<StandingRsvp> findBySeriesIdInAndUserId(Collection<Long> seriesIds, Long userId);
}
