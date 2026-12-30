package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.league.casual.domain.GameSeries;
import java.time.Instant;
import java.time.LocalDate;

public record SeriesDate(GameSeries series, LocalDate date, Instant start, boolean skipped) {}
