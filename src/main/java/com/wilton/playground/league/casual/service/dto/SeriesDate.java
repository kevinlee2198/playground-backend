package com.wilton.playground.league.casual.service.dto;

import java.time.LocalDate;

/** Identifies one occurrence of a series for batch RSVP lookups. */
public record SeriesDate(Long seriesId, LocalDate date) {}
