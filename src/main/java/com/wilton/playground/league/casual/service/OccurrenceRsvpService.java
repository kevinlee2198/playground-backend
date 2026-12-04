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

public interface OccurrenceRsvpService {

    UpsertOccurrenceRsvpResult upsertOccurrenceRsvp(UpsertOccurrenceRsvpRequest request, PlaygroundPrincipal principal);

    OccurrenceRsvp removeOccurrenceRsvp(Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal);

    WithdrawalResult withdrawFromOccurrence(Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal);

    void tombstoneOccurrence(GameSeries series, LocalDate occurrenceDate);

    void untombstoneOccurrence(GameSeries series, LocalDate occurrenceDate);

    void promoteUpToCapForFutureOccurrences(GameSeries series);

    void dropRsvpsForDepartedMember(Long groupId, Long userId);

    Map<SeriesDate, List<OccurrenceRsvp>> findForOccurrences(Collection<SeriesDate> occurrences);

    Map<SeriesDate, OccurrenceRsvp> findMineForOccurrences(
            Collection<SeriesDate> occurrences, PlaygroundPrincipal principal);
}
