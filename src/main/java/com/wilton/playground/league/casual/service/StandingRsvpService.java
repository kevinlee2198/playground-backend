package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import com.wilton.playground.league.casual.service.dto.UpsertStandingRsvpRequest;
import java.util.Collection;
import java.util.Map;

public interface StandingRsvpService {

    StandingRsvp upsertStandingRsvp(UpsertStandingRsvpRequest request, PlaygroundPrincipal principal);

    boolean removeStandingRsvp(Long seriesId, PlaygroundPrincipal principal);

    void sweepForSeries(Long seriesId);

    Map<Long, StandingRsvp> findMineForSeries(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
