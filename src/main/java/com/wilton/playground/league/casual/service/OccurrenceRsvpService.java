package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpRequest;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpResult;
import com.wilton.playground.league.casual.service.dto.WithdrawalResult;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Per-occurrence RSVPs with a capped waitlist (PR 10 spec §2.5, §4.1–4.3). Every mutation is
 * Cerbos-checked on {@code game_series} as a member-level verb and only ever writes the caller's
 * own row; a denied caller is a non-member and sees the series as not found. All writers take the
 * series row lock first (§3.4).
 */
public interface OccurrenceRsvpService {

    UpsertOccurrenceRsvpResult upsertOccurrenceRsvp(UpsertOccurrenceRsvpRequest request, PlaygroundPrincipal principal);

    /**
     * Clears the caller's answer. Returns null when the caller is now a non-responder, or the row
     * re-derived from the caller's standing RSVP when one covers the date (§4.2).
     */
    OccurrenceRsvp removeOccurrenceRsvp(Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal);

    /**
     * Post-materialization dropout: the caller's YES/WAITLIST row becomes NO, the waitlist is
     * drained up to the cap, and on singles games the participant rows follow (§4.3).
     */
    WithdrawalResult withdrawFromOccurrence(Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal);

    /** Skip-date hook (caller holds the series lock): tombstones every live row of the occurrence. */
    void tombstoneOccurrence(GameSeries series, LocalDate occurrenceDate);

    /** Un-skip hook (caller holds the series lock): restores the rows, then drains the waitlist. */
    void untombstoneOccurrence(GameSeries series, LocalDate occurrenceDate);

    /** Cap-raise hook (caller holds the series lock): drains every future waitlist up to the new cap. */
    void promoteUpToCapForFutureOccurrences(GameSeries series);

    /**
     * Membership-departure hook, same transaction (§3.6): drops the member's standing and
     * unresolved RSVPs in the group's ACTIVE series with waitlist promotion, and withdraws them
     * from future SCHEDULED materialized games.
     */
    void dropRsvpsForDepartedMember(Long groupId, Long userId);

    /** Live rows per requested occurrence, in display order; absent keys map to empty lists. */
    Map<SeriesDate, List<OccurrenceRsvp>> findForOccurrences(Collection<SeriesDate> occurrences);

    /** The principal's live row per requested occurrence; absent when none (or anonymous). */
    Map<SeriesDate, OccurrenceRsvp> findMineForOccurrences(
            Collection<SeriesDate> occurrences, PlaygroundPrincipal principal);
}
