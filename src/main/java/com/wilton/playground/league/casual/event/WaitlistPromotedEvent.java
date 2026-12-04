package com.wilton.playground.league.casual.event;

import java.time.LocalDate;

public record WaitlistPromotedEvent(Long seriesId, LocalDate localOccurrenceDate, Long userId, Long gameId) {}
