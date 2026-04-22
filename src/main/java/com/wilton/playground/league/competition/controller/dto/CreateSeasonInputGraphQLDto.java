package com.wilton.playground.league.competition.controller.dto;

import java.time.LocalDate;

public record CreateSeasonInputGraphQLDto(Long leagueId, String name, LocalDate startDate, LocalDate endDate) {}
