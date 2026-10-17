package com.wilton.playground.league.competition.controller.dto.error;

import java.time.LocalDate;

public record SeasonEndDatePassedError(String message, Long seasonId, LocalDate endDate) {}
