package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.LocalDate;

public record StandingRsvpGraphQLDto(
        Long id, Long seriesId, Long userId, RsvpStatus defaultStatus, LocalDate startsFromDate) {}
