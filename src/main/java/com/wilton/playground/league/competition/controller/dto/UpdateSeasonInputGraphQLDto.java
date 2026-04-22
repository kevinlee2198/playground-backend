package com.wilton.playground.league.competition.controller.dto;

import java.time.LocalDate;

public record UpdateSeasonInputGraphQLDto(
        Long seasonId, String name, LocalDate startDate, LocalDate endDate, Long expectedVersion) {}
