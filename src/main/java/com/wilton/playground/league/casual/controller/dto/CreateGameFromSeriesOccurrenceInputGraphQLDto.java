package com.wilton.playground.league.casual.controller.dto;

import java.time.LocalDate;

public record CreateGameFromSeriesOccurrenceInputGraphQLDto(Long seriesId, LocalDate occurrenceDate) {}
