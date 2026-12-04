package com.wilton.playground.league.casual.service.dto;

import java.time.LocalDate;

public sealed interface OccurrenceNotificationUnit {

    record Unmaterialized(Long seriesId, LocalDate occurrenceDate) implements OccurrenceNotificationUnit {}

    record Materialized(Long gameId) implements OccurrenceNotificationUnit {}
}
