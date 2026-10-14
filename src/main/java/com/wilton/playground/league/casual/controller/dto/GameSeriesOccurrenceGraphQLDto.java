package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import java.time.Instant;
import java.time.LocalDate;

public record GameSeriesOccurrenceGraphQLDto(
        GameSeriesGraphQLDto series,
        LocalDate localOccurrenceDate,
        Instant startInstant,
        boolean isSkipped,
        GameGraphQLDto materializedGame) {}
