package com.wilton.playground.league.competition.service.dto;

import java.time.LocalDate;

public record CreateSeasonRequest(Long leagueId, String name, LocalDate startDate, LocalDate endDate) {}
