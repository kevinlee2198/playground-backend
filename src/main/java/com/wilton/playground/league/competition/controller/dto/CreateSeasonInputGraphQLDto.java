package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;

public record CreateSeasonInputGraphQLDto(
        @NotNull UUID requestId, Long leagueId, String name, LocalDate startDate, LocalDate endDate) {}
