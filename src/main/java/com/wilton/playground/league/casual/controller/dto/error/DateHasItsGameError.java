package com.wilton.playground.league.casual.controller.dto.error;

import java.time.LocalDate;

public record DateHasItsGameError(String message, Long seriesId, LocalDate date) {}
