package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.Instant;
import java.time.LocalDate;

public record GameSeriesOccurrence(
        GameSeries series,
        LocalDate localOccurrenceDate,
        Instant startInstant,
        boolean skipped,
        Game materializedGame) {}
