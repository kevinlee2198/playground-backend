package com.wilton.playground.league.casual.controller.dto;

import java.time.LocalDate;

public record GameSeriesSkipDateInputGraphQLDto(Long seriesId, LocalDate date) {}
