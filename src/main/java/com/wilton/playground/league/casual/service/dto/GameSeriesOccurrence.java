package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.Instant;
import java.time.LocalDate;

/**
 * One computed occurrence of a series — virtual, never persisted.
 *
 * @param startInstant DTSTART's wall-clock time on {@code localOccurrenceDate} in the group timezone
 * @param materializedGame the game created for this occurrence, or null
 */
public record GameSeriesOccurrence(
        GameSeries series,
        LocalDate localOccurrenceDate,
        Instant startInstant,
        boolean skipped,
        Game materializedGame) {}
