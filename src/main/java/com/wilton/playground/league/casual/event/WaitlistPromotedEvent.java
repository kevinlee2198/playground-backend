package com.wilton.playground.league.casual.event;

import java.time.LocalDate;
import java.util.UUID;

public record WaitlistPromotedEvent(
        UUID eventId, Long seriesId, LocalDate localOccurrenceDate, Long userId, Long gameId) {

    public WaitlistPromotedEvent(Long seriesId, LocalDate localOccurrenceDate, Long userId, Long gameId) {
        this(UUID.randomUUID(), seriesId, localOccurrenceDate, userId, gameId);
    }
}
