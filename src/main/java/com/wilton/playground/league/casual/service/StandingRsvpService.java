package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import com.wilton.playground.league.casual.service.dto.UpsertStandingRsvpRequest;
import java.util.Collection;
import java.util.Map;

/**
 * A member's default answer for a series, derived onto upcoming occurrences as
 * {@code STANDING_DERIVED} rows (PR 10 spec §2.6, §4.4). Explicit answers always win; a change to
 * the standing reconciles the member's future derived rows in place.
 */
public interface StandingRsvpService {

    /** Creates or changes the caller's standing and applies it to the next two weeks immediately. */
    StandingRsvp upsertStandingRsvp(UpsertStandingRsvpRequest request, PlaygroundPrincipal principal);

    /**
     * Deletes the caller's standing. On an ACTIVE series the caller's future derived rows go too
     * (with waitlist promotion); on an ENDED series occurrence rows stay read-only. False when none.
     */
    boolean removeStandingRsvp(Long seriesId, PlaygroundPrincipal principal);

    /**
     * Derives every standing onto the series' occurrences in the next two weeks. Principal-free:
     * the nightly job (PR 12) and the un-skip hook call it. Takes the series lock; no-op on ENDED.
     */
    void sweepForSeries(Long seriesId);

    /** The principal's standing per series ({@code GameSeries.myStandingRsvp}); absent when none or anonymous. */
    Map<Long, StandingRsvp> findMineForSeries(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
