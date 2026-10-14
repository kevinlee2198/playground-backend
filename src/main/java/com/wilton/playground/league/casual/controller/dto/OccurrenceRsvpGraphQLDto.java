package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import java.time.Instant;
import java.time.LocalDate;

public record OccurrenceRsvpGraphQLDto(
        Long id,
        Long seriesId,
        LocalDate localOccurrenceDate,
        Long userId,
        RsvpStatus status,
        RsvpSource source,
        String guestName,
        Instant waitlistedAt,
        Instant createdAt) {}
