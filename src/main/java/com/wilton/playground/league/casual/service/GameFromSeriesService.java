package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import java.time.LocalDate;

public interface GameFromSeriesService {

    MaterializationResult createGameFromSeriesOccurrence(
            Long seriesId, LocalDate occurrenceDate, PlaygroundPrincipal principal);
}
