package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import java.time.LocalDate;

public interface GameFromSeriesService {

    /**
     * Turns one series occurrence into a real {@code Game} (PR 9 spec §4.3). Any active group member
     * may materialize; non-members see the series as not found. Idempotent: a second call for the
     * same occurrence returns the existing game with {@code created = false} and no side effects.
     */
    MaterializationResult createGameFromSeriesOccurrence(
            Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal);
}
