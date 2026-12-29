package com.wilton.playground.league.competition.service.dto;

import java.time.LocalDate;
import java.util.UUID;

public record CreateSeasonRequest(UUID requestId, Long leagueId, String name, LocalDate startDate, LocalDate endDate) {}
