package com.wilton.playground.league.casual.controller.dto;

import java.time.LocalDate;

public record ReplacedGameSeriesInputGraphQLDto(Long seriesId, LocalDate lastDay) {}
