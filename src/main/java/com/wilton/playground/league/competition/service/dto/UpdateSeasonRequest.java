package com.wilton.playground.league.competition.service.dto;

import java.time.LocalDate;

public record UpdateSeasonRequest(
        Long seasonId, String name, LocalDate startDate, LocalDate endDate, Long expectedVersion) {}
